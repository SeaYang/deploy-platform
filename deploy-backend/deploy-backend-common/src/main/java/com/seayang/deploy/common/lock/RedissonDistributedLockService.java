package com.seayang.deploy.common.lock;

import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * {@link DistributedLockService} 的 Redisson 实现。
 *
 * <p>核心规则（设计文档 3 / 5.2 章）：</p>
 * <ul>
 *     <li>waitTime 默认 0（只试一次）；显式传入的 waitTime 超过 {@code maxWaitTime} 时截断并记 warn；</li>
 *     <li>leaseTime 为 null 或 {@code <= 0} 时以 -1 传给 Redisson（其哨兵值），走 watchdog 自动续期；</li>
 *     <li>{@link #unlock(String)} 直接调 {@code RLock.unlock()}，<b>不用</b> {@code isHeldByCurrentThread()} 预判：
 *         后者是 HEXISTS 读命令，{@code readMode: SLAVE} 下可能因复制滞后把真正的持有者误判为非持有者，
 *         若再按"非持有者不释放"处理就会漏掉一把活锁，且 unlock 未被调用意味着 watchdog 续期也不会取消，
 *         这把锁将永不释放。非持有者由 Redisson 抛 {@code IllegalMonitorStateException}，转为
 *         {@code IllegalStateException}；</li>
 *     <li>模板路径 unlock 失败只记 <b>error</b> 日志（不是 warn）：unlock 失败意味着这把锁要等租约过期才能被别人拿到，
 *         需要能被监控到；</li>
 *     <li>Redis 不可用 fail-fast：{@code executeWithLock} 包装为 {@link LockAcquisitionException}，action 不执行。</li>
 * </ul>
 */
@Slf4j
public class RedissonDistributedLockService implements DistributedLockService {

    /** Redisson 的 leaseTime 哨兵值：传 -1 表示不设固定租约、启用 watchdog 续期 */
    private static final long WATCHDOG_LEASE = -1L;

    private final RedissonClient redissonClient;

    private final LockKeyGenerator keyGenerator;

    private final LockProperties properties;

    public RedissonDistributedLockService(RedissonClient redissonClient, LockKeyGenerator keyGenerator, LockProperties properties) {
        this.redissonClient = Objects.requireNonNull(redissonClient, "redissonClient");
        this.keyGenerator = Objects.requireNonNull(keyGenerator, "keyGenerator");
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    // ------------------------------------------------------------------ 手动路径

    @Override
    public boolean tryLock(String key) {
        return tryLock(key, properties.getDefaultWaitTime(), null);
    }

    @Override
    public boolean tryLock(String key, Duration waitTime) {
        return tryLock(key, waitTime, null);
    }

    @Override
    public boolean tryLock(String key, Duration waitTime, Duration leaseTime) {
        String fullKey = keyGenerator.fullKey(key);
        long wait = capWaitTime(fullKey, toMillis(waitTime, properties.getDefaultWaitTime()));
        // leaseTime 为 null / 0 / 负数 时传 -1：Redisson 对 -1 不设租约、启用 watchdog 续期
        long lease = leaseTime == null || leaseTime.isNegative() || leaseTime.isZero()
                ? WATCHDOG_LEASE : leaseTime.toMillis();
        try {
            RLock lock = redissonClient.getLock(fullKey);
            boolean acquired = lock.tryLock(wait, lease, TimeUnit.MILLISECONDS);
            if (acquired) {
                log.debug("获取分布式锁成功, key={}, waitTime={}ms, leaseTime={}", fullKey, wait,
                        lease == WATCHDOG_LEASE ? "watchdog" : lease + "ms");
            } else {
                log.warn("获取分布式锁失败, key={}, waitTime={}ms", fullKey, wait);
            }
            return acquired;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockAcquisitionException("获取分布式锁被中断, key=" + fullKey, e);
        } catch (LockAcquisitionException e) {
            throw e;
        } catch (RuntimeException e) {
            // Redis 不可用等：fail-fast，统一包装，避免业务侧直接依赖 Redisson 异常类型
            throw new LockAcquisitionException("获取分布式锁失败, key=" + fullKey + ", cause=" + e.getMessage(), e);
        }
    }

    private static long toMillis(Duration duration, Duration fallback) {
        return (duration == null ? fallback : duration).toMillis();
    }

    /** waitTime 超过配置上限时截断并记 warn，防止无限等待耗尽线程 */
    private long capWaitTime(String fullKey, long waitMillis) {
        long max = properties.getMaxWaitTime() == null ? LockProperties.DEFAULT_MAX_WAIT_TIME.toMillis()
                : properties.getMaxWaitTime().toMillis();
        if (waitMillis > max) {
            log.warn("分布式锁等待时长超过上限, 已截断, key={}, waitTime={}ms, maxWaitTime={}ms", fullKey, waitMillis, max);
            return max;
        }
        return Math.max(0, waitMillis);
    }

    @Override
    public void unlock(String key) {
        String fullKey = keyGenerator.fullKey(key);
        try {
            redissonClient.getLock(fullKey).unlock();
            log.debug("释放分布式锁成功, key={}", fullKey);
        } catch (IllegalMonitorStateException e) {
            // 非持有者 unlock：重复 unlock / 跨线程 unlock，几乎总是代码缺陷，抛出让 bug 暴露而不是静默
            log.error("释放分布式锁失败, 当前线程非持有者, key={}", fullKey);
            throw new IllegalStateException("当前线程未持有分布式锁, key=" + fullKey, e);
        }
    }

    @Override
    public boolean isHeldByCurrentThread(String key) {
        String fullKey = keyGenerator.fullKey(key);
        return redissonClient.getLock(fullKey).isHeldByCurrentThread();
    }

    // ------------------------------------------------------------------ 模板路径

    @Override
    public <T> T executeWithLock(String key, Supplier<T> action) {
        return executeWithLock(key, properties.getDefaultWaitTime(), null, action);
    }

    @Override
    public <T> T executeWithLock(String key, Duration waitTime, Supplier<T> action) {
        return executeWithLock(key, waitTime, null, action);
    }

    @Override
    public <T> T executeWithLock(String key, Duration waitTime, Duration leaseTime, Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        String fullKey = keyGenerator.fullKey(key);
        if (!tryLock(key, waitTime, leaseTime)) {
            throw new LockAcquisitionException("操作正在进行中，请稍后再试, key=" + fullKey);
        }
        try {
            return action.get();
        } finally {
            unlockQuietly(fullKey);
        }
    }

    @Override
    public void executeWithLockVoid(String key, Runnable action) {
        executeWithLockVoid(key, properties.getDefaultWaitTime(), null, action);
    }

    @Override
    public void executeWithLockVoid(String key, Duration waitTime, Runnable action) {
        executeWithLockVoid(key, waitTime, null, action);
    }

    @Override
    public void executeWithLockVoid(String key, Duration waitTime, Duration leaseTime, Runnable action) {
        Objects.requireNonNull(action, "action");
        String fullKey = keyGenerator.fullKey(key);
        if (!tryLock(key, waitTime, leaseTime)) {
            throw new LockAcquisitionException("操作正在进行中，请稍后再试, key=" + fullKey);
        }
        try {
            action.run();
        } finally {
            unlockQuietly(fullKey);
        }
    }

    /** 模板路径 unlock 失败只记 error 日志：调用方无法处理，且续期已取消，锁会在 ≤ 一个租约内过期 */
    private void unlockQuietly(String fullKey) {
        try {
            redissonClient.getLock(fullKey).unlock();
            log.debug("释放分布式锁成功, key={}", fullKey);
        } catch (RuntimeException e) {
            log.error("释放分布式锁失败, key={}, 锁将在一个租约内自动过期, cause={}", fullKey, e.getMessage());
        }
    }
}
