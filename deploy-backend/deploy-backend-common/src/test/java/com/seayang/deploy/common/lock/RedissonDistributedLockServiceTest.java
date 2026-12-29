package com.seayang.deploy.common.lock;

import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 不依赖 Redis 的单元测试：Mock {@link RedissonClient} / {@link RLock}，验证参数换算、截断、
 * watchdog 租约哨兵值、Redis 异常的 fail-fast 包装与 unlock 规则。
 */
class RedissonDistributedLockServiceTest {

    private static final String KEY = "app:order-service";

    private static final String FULL_KEY = LockProperties.DEFAULT_KEY_PREFIX + KEY;

    private final RedissonClient client = mock(RedissonClient.class);

    private final RLock lock = mock(RLock.class);

    private final RedissonDistributedLockService service =
            new RedissonDistributedLockService(client, new LockKeyGenerator(LockProperties.DEFAULT_KEY_PREFIX), new LockProperties());

    private void stubLock() {
        when(client.getLock(FULL_KEY)).thenReturn(lock);
    }

    @Test
    void tryLockShouldUseWatchdogWhenLeaseAbsent() throws Exception {
        stubLock();
        when(lock.tryLock(0L, -1L, TimeUnit.MILLISECONDS)).thenReturn(true);

        assertTrue(service.tryLock(KEY));

        // waitTime=0（只试一次）、leaseTime=-1（Redisson 不设租约、启用 watchdog）
        verify(lock).tryLock(0L, -1L, TimeUnit.MILLISECONDS);
    }

    @Test
    void tryLockShouldPassExplicitWaitAndLeaseInMillis() throws Exception {
        stubLock();
        when(lock.tryLock(5_000L, 60_000L, TimeUnit.MILLISECONDS)).thenReturn(true);

        assertTrue(service.tryLock(KEY, Duration.ofSeconds(5), Duration.ofSeconds(60)));

        verify(lock).tryLock(5_000L, 60_000L, TimeUnit.MILLISECONDS);
    }

    @Test
    void tryLockShouldCapWaitTimeAtConfiguredMax() throws Exception {
        LockProperties props = new LockProperties();
        props.setMaxWaitTime(Duration.ofSeconds(30));
        RedissonDistributedLockService capped =
                new RedissonDistributedLockService(client, new LockKeyGenerator(LockProperties.DEFAULT_KEY_PREFIX), props);
        stubLock();
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(false);

        capped.tryLock(KEY, Duration.ofSeconds(120));

        // 120s 被截断为 30s 上限
        verify(lock).tryLock(eq(30_000L), anyLong(), any(TimeUnit.class));
    }

    @Test
    void tryLockShouldFallBackToDefaultWaitTimeWhenNull() throws Exception {
        LockProperties props = new LockProperties();
        props.setDefaultWaitTime(Duration.ofSeconds(2));
        RedissonDistributedLockService svc =
                new RedissonDistributedLockService(client, new LockKeyGenerator(LockProperties.DEFAULT_KEY_PREFIX), props);
        stubLock();
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);

        svc.tryLock(KEY, null);

        verify(lock).tryLock(eq(2_000L), anyLong(), any(TimeUnit.class));
    }

    @Test
    void tryLockShouldPropagateRedisFailureAsLockAcquisitionException() throws Exception {
        when(client.getLock(anyString())).thenThrow(new IllegalStateException("redis down"));

        LockAcquisitionException ex = assertThrows(LockAcquisitionException.class, () -> service.tryLock(KEY));

        assertTrue(ex.getMessage().contains("redis down"));
        assertInstanceOf(com.seayang.deploy.common.exception.BusinessException.class, ex);
        verify(lock, never()).tryLock(anyLong(), anyLong(), any());
    }

    @Test
    void tryLockShouldRestoreInterruptFlagWhenInterrupted() throws Exception {
        stubLock();
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class)))
                .thenThrow(new InterruptedException("interrupted"));

        try {
            assertThrows(LockAcquisitionException.class, () -> service.tryLock(KEY));
            assertTrue(Thread.currentThread().isInterrupted(), "中断标志应被恢复");
        } finally {
            assertTrue(Thread.interrupted(), "清理中断标志");
        }
    }

    @Test
    void unlockShouldConvertIllegalMonitorState() {
        stubLock();
        org.mockito.Mockito.doThrow(new IllegalMonitorStateException("not owner"))
                .when(lock).unlock();

        assertThrows(IllegalStateException.class, () -> service.unlock(KEY));
    }

    @Test
    void executeWithLockShouldNotRunActionWhenNotAcquired() throws Exception {
        stubLock();
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(false);

        assertThrows(LockAcquisitionException.class, () -> service.executeWithLock(KEY, () -> "x"));

        verify(lock, never()).unlock();
    }

    @Test
    void executeWithLockShouldUnlockWhenActionThrows() throws Exception {
        stubLock();
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);

        IllegalStateException boom = new IllegalStateException("boom");
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.executeWithLock(KEY, () -> { throw boom; }));

        assertEquals(boom, thrown, "业务异常应原样抛出");
        verify(lock).unlock();
    }

    @Test
    void executeWithLockShouldSwallowUnlockFailure() throws Exception {
        stubLock();
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalStateException("redis gone"))
                .when(lock).unlock();

        // unlock 失败只记 error 日志，不覆盖业务结果
        assertEquals("ok", service.executeWithLock(KEY, () -> "ok"));
    }

    @Test
    void executeWithLockVoidShouldRunAndUnlock() throws Exception {
        stubLock();
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        boolean[] ran = {false};

        service.executeWithLockVoid(KEY, () -> ran[0] = true);

        assertTrue(ran[0]);
        verify(lock).unlock();
    }
}
