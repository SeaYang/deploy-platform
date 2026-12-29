package com.seayang.deploy.common.lock;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 连本地 Redis 的集成测试，覆盖设计文档第 8 章的测试要点。
 *
 * <p>使用两个独立 {@link RedissonClient}（两个"实例"），验证跨实例互斥——单客户端内的可重入计数
 * 会掩盖跨实例的问题，所以"同 key 并发"和"非持有者"用例都跨客户端执行。</p>
 *
 * <p>watchdog 用例依赖 Redisson 默认租约 30s / 每 10s 续期；为缩短测试时间，这里把
 * {@code lockWatchdogTimeout} 调小为 3s（每 1s 续期），并据此缩短等待时长。</p>
 */
class DistributedLockServiceIntegrationTest {

    /** 缩短的 watchdog 租约：3s，Redisson 每 1s 续期一次 */
    private static final int WATCHDOG_TIMEOUT_MS = 3_000;

    private static RedissonClient clientA;

    private static RedissonClient clientB;

    /** 实例 A 的锁服务（主被测对象） */
    private static DistributedLockService serviceA;

    /** 实例 B 的锁服务，模拟另一个进程 */
    private static DistributedLockService serviceB;

    private static String prefix;

    @BeforeAll
    static void setUp() {
        RedisTestSupport.assumeRedisAvailable();
        prefix = "it:lock:" + System.currentTimeMillis() + ":";
        clientA = newClient(32);
        clientB = newClient(32);
        serviceA = newService(clientA);
        serviceB = newService(clientB);
    }

    /** 两个独立的 RedissonClient 模拟两个实例；watchdog 租约缩短为 3s（每 1s 续期）以加快用例 */
    private static RedissonClient newClient(int poolSize) {
        Config config = new Config();
        config.useSingleServer()
                .setAddress("redis://" + RedisTestSupport.HOST + ":" + RedisTestSupport.PORT)
                .setConnectionMinimumIdleSize(1).setConnectionPoolSize(poolSize)
                .setSubscriptionConnectionMinimumIdleSize(1).setSubscriptionConnectionPoolSize(poolSize);
        config.setLockWatchdogTimeout(WATCHDOG_TIMEOUT_MS);
        return Redisson.create(config);
    }

    private static DistributedLockService newService(RedissonClient client) {
        LockProperties props = new LockProperties();
        props.setKeyPrefix(prefix);
        return new RedissonDistributedLockService(client, new LockKeyGenerator(prefix), props);
    }

    @AfterAll
    static void tearDown() {
        if (clientA != null) {
            clientA.shutdown();
        }
        if (clientB != null) {
            clientB.shutdown();
        }
    }

    @BeforeEach
    void cleanRedis() {
        // 每个用例独占随机 key，清理只为兜底，避免残留影响 TTL 观测
        clientA.getKeys().delete(prefix + "*");
    }

    private String key() {
        return "test:" + UUID.randomUUID();
    }

    private boolean keyExists(String key) {
        return clientA.getBucket(prefix + key).isExists();
    }

    private long ttlMillis(String key) {
        long ttl = clientA.getBucket(prefix + key).remainTimeToLive();
        return ttl;
    }

    // ------------------------------------------------------------------ 单线程加解锁

    @Test
    void tryLockShouldCreateKeyAndUnlockShouldRemoveIt() {
        String key = key();

        assertTrue(serviceA.tryLock(key));
        assertTrue(keyExists(key));
        assertTrue(serviceA.isHeldByCurrentThread(key));

        serviceA.unlock(key);
        assertFalse(keyExists(key));
        assertFalse(serviceA.isHeldByCurrentThread(key));
    }

    // ------------------------------------------------------------------ 同 key 并发：恰好 1 个成功

    @Test
    void concurrentTryLockShouldAllowExactlyOneWinner() throws Exception {
        String key = key();
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        List<Future<Boolean>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                // 一半走实例 A，一半走实例 B，验证跨实例互斥
                DistributedLockService svc = i % 2 == 0 ? serviceA : serviceB;
                futures.add(pool.submit(() -> {
                    start.await();
                    return svc.tryLock(key);
                }));
            }
            start.countDown();
            for (Future<Boolean> f : futures) {
                if (f.get(10, TimeUnit.SECONDS)) {
                    wins.incrementAndGet();
                }
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, wins.get());
        clientA.getLock(prefix + key).forceUnlock();
    }

    // ------------------------------------------------------------------ 可重入

    @Test
    void reentrantLockShouldRequireMatchingUnlocks() {
        String key = key();

        assertTrue(serviceA.tryLock(key));
        assertTrue(serviceA.tryLock(key));
        assertEquals(2, reentrantCount(key));
        assertTrue(keyExists(key));

        serviceA.unlock(key);
        assertTrue(keyExists(key), "重入计数未减到 0，key 仍应存在");
        serviceA.unlock(key);
        assertFalse(keyExists(key));
    }

    private int reentrantCount(String key) {
        return clientA.getLock(prefix + key).getHoldCount();
    }

    // ------------------------------------------------------------------ 固定租约：到期自动释放

    @Test
    void fixedLeaseShouldExpireAndAllowOtherInstanceToAcquire() throws Exception {
        String key = key();

        assertTrue(serviceA.tryLock(key, Duration.ZERO, Duration.ofMillis(800)));
        long ttl = ttlMillis(key);
        assertTrue(ttl > 0 && ttl <= 800, "固定租约应设置 TTL, actual=" + ttl);

        Thread.sleep(1_200);
        assertFalse(keyExists(key), "租约到期后 key 应被 Redis 删除");
        assertTrue(serviceB.tryLock(key), "实例 B 应能在租约过期后获取");
        serviceB.unlock(key);
    }

    // ------------------------------------------------------------------ 限时等待（Pub/Sub）

    @Test
    void timedWaitShouldBeWokenByUnlock() throws Exception {
        String key = key();
        assertTrue(serviceA.tryLock(key));

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            long begin = System.nanoTime();
            // RLock 与线程绑定：等待者线程获取后必须在同一线程内释放
            Future<Boolean> waiter = pool.submit(() -> {
                boolean acquired = serviceB.tryLock(key, Duration.ofSeconds(5));
                if (acquired) {
                    serviceB.unlock(key);
                }
                return acquired;
            });
            Thread.sleep(300);
            serviceA.unlock(key);
            assertTrue(waiter.get(5, TimeUnit.SECONDS), "持有者释放后等待者应被唤醒并获取成功");
            long elapsedMs = (System.nanoTime() - begin) / 1_000_000;
            assertTrue(elapsedMs < 2_000, "应由 unlock 事件唤醒而非等到超时, elapsed=" + elapsedMs + "ms");
        } finally {
            pool.shutdownNow();
        }
        assertFalse(keyExists(key), "等待者释放后 key 应消失");
    }

    @Test
    void timedWaitShouldReturnFalseWhenLockHeldBeyondWaitTime() throws Exception {
        String key = key();
        assertTrue(serviceA.tryLock(key));

        long begin = System.nanoTime();
        assertFalse(serviceB.tryLock(key, Duration.ofMillis(500)));
        long elapsedMs = (System.nanoTime() - begin) / 1_000_000;
        assertTrue(elapsedMs >= 450, "应至少等待满 waitTime, elapsed=" + elapsedMs + "ms");
        assertTrue(elapsedMs < 2_000, "不应过度等待, elapsed=" + elapsedMs + "ms");

        serviceA.unlock(key);
    }

    // ------------------------------------------------------------------ 非持有者 unlock

    @Test
    void unlockByNonOwnerShouldThrowAndKeepLock() throws Exception {
        String key = key();
        assertTrue(serviceA.tryLock(key));

        // 另一个线程（同实例）不是持有者
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            IllegalStateException ex = pool.submit(() -> {
                try {
                    serviceA.unlock(key);
                    return null;
                } catch (IllegalStateException e) {
                    return e;
                }
            }).get(5, TimeUnit.SECONDS);
            assertNotNull(ex, "非持有者 unlock 应抛 IllegalStateException");
        } finally {
            pool.shutdownNow();
        }
        assertTrue(keyExists(key), "非持有者 unlock 不应误删他人的锁");

        // 另一个实例同样不是持有者
        assertThrows(IllegalStateException.class, () -> serviceB.unlock(key));
        assertTrue(keyExists(key));

        serviceA.unlock(key);
    }

    // ------------------------------------------------------------------ executeWithLock

    @Test
    void executeWithLockShouldReleaseOnSuccessAndPropagateException() {
        String key = key();

        String result = serviceA.executeWithLock(key, () -> {
            assertTrue(keyExists(key));
            return "done";
        });
        assertEquals("done", result);
        assertFalse(keyExists(key));

        IllegalStateException boom = new IllegalStateException("boom");
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> serviceA.executeWithLock(key, () -> { throw boom; }));
        assertEquals(boom, thrown);
        assertFalse(keyExists(key), "业务异常后锁也应释放");
    }

    @Test
    void executeWithLockShouldFailFastWhenOtherInstanceHolds() {
        String key = key();
        assertTrue(serviceB.tryLock(key));
        try {
            LockAcquisitionException ex = assertThrows(LockAcquisitionException.class,
                    () -> serviceA.executeWithLock(key, () -> "should not run"));
            assertTrue(ex instanceof com.seayang.deploy.common.exception.BusinessException);
        } finally {
            serviceB.unlock(key);
        }
    }

    // ------------------------------------------------------------------ watchdog

    @Test
    void watchdogShouldRenewLeaseWhileHolderThreadIsAlive() throws Exception {
        String key = key();
        AtomicBoolean running = new AtomicBoolean(true);
        ExecutorService holder = Executors.newSingleThreadExecutor();
        try {
            holder.submit(() -> {
                assertTrue(serviceA.tryLock(key));
                try {
                    long deadline = System.currentTimeMillis() + 4_000;
                    while (running.get() && System.currentTimeMillis() < deadline) {
                        Thread.sleep(50);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    serviceA.unlock(key);
                }
            });
            // 等 holder 拿到锁
            assertTrue(waitUntil(() -> keyExists(key), 2_000), "holder 应已获取锁");

            // 观测超过一个租约（3s）的时间：TTL 若持续被重置，key 就不会消失
            long minTtlObserved = Long.MAX_VALUE;
            long until = System.currentTimeMillis() + 3_500;
            while (System.currentTimeMillis() < until) {
                assertTrue(keyExists(key), "watchdog 续期期间 key 不应过期");
                minTtlObserved = Math.min(minTtlObserved, ttlMillis(key));
                Thread.sleep(100);
            }
            assertTrue(minTtlObserved > 0, "TTL 应始终为正, min=" + minTtlObserved);
        } finally {
            running.set(false);
            holder.shutdown();
            holder.awaitTermination(5, TimeUnit.SECONDS);
        }
        assertFalse(keyExists(key), "holder 结束并 unlock 后 key 应释放");
    }

    @Test
    void lockShouldSurviveAfterHolderThreadEndsWithoutUnlock() throws Exception {
        String key = key();
        ExecutorService holder = Executors.newSingleThreadExecutor();
        holder.submit(() -> serviceA.tryLock(key)).get(5, TimeUnit.SECONDS);
        holder.shutdown();
        holder.awaitTermination(5, TimeUnit.SECONDS);

        // 文档 5.5：watchdog 由进程级调度器驱动，与持锁线程是否结束无关。
        // 等待超过一个租约（3s），key TTL 仍在被重置、锁不释放——用例的目的是让这个行为在测试里被看见
        Thread.sleep(4_000);
        assertTrue(keyExists(key), "线程结束但未 unlock，watchdog 仍续期，锁不应释放");
        assertFalse(serviceB.tryLock(key), "实例 B 不应能获取仍被续期的锁");

        // 进程侧的兜底：强制释放（模拟 9 章管理接口的 forceUnlock）
        assertTrue(clientA.getLock(prefix + key).forceUnlock());
        assertFalse(keyExists(key));
    }

    @Test
    void watchdogShouldStopWhenClientShutsDownAndLockExpiresWithinOneLease() throws Exception {
        String key = key();
        RedissonClient ephemeral = newClient(4);
        DistributedLockService ephemeralService = newService(ephemeral);
        try {
            assertTrue(ephemeralService.tryLock(key));
        } finally {
            ephemeral.shutdown();
        }
        // 进程退出 = 续期停止，锁在 ≤ 一个租约内自动释放（默认 30s，这里 3s）
        assertTrue(waitUntil(() -> !keyExists(key), WATCHDOG_TIMEOUT_MS + 2_000),
                "客户端关闭后锁应在一个租约内过期");
        assertTrue(serviceB.tryLock(key));
        serviceB.unlock(key);
    }

    // ------------------------------------------------------------------ 辅助

    private static boolean waitUntil(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(50);
        }
        return condition.getAsBoolean();
    }
}
