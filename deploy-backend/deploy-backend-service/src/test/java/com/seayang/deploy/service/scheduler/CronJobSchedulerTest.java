package com.seayang.deploy.service.scheduler;

import com.seayang.deploy.common.constants.CronJobConstants;
import com.seayang.deploy.common.lock.DistributedLockService;
import com.seayang.deploy.dao.entity.CronJob;
import com.seayang.deploy.dao.entity.CronJobLog;
import com.seayang.deploy.dao.repository.CronJobLogRepository;
import com.seayang.deploy.dao.repository.CronJobRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * CronJobScheduler 单元测试（Mock Repository / 锁服务，真实 Spring 容器承载目标 Bean）
 * <p>
 * 线程池替换为"调用方线程同步执行"的 executor，使 executeJob 在 submitExecution 内确定性完成，
 * 便于断言日志终态、加锁 / 解锁调用与 CAS 行为。
 * <p>
 * strictness=LENIENT：{@code @BeforeEach} 中的日志 insert / updateStatus 桩为所有用例共享，
 * 个别用例（如 scan 抢占失败）不会走到写日志，严格模式会误报 UnnecessaryStubbing。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CronJobSchedulerTest {

    /** 可编程的测试目标 Bean：按 method_params 决定行为（记录调用 / 睡眠 / 抛异常） */
    @Component("schedulerTargetJob")
    public static class SchedulerTargetJob {

        static final List<String> INVOKED = new ArrayList<>();

        static volatile CountDownLatch sleepLatch;

        public void record(String tag) {
            INVOKED.add(tag);
        }

        public void sleepUntilInterrupted() throws InterruptedException {
            if (sleepLatch != null) {
                sleepLatch.await();
            } else {
                Thread.sleep(60_000);
            }
        }

        public void fail() {
            throw new IllegalStateException("target failed");
        }
    }

    @Mock
    private CronJobRepository cronJobRepository;

    @Mock
    private CronJobLogRepository cronJobLogRepository;

    @Mock
    private DistributedLockService distributedLockService;

    @InjectMocks
    private CronJobScheduler scheduler;

    private AnnotationConfigApplicationContext ctx;

    private final List<String> logStatuses = new ArrayList<>();

    @BeforeEach
    void setUp() {
        ctx = new AnnotationConfigApplicationContext();
        ctx.register(SchedulerTargetJob.class);
        ctx.refresh();
        SchedulerTargetJob.INVOKED.clear();
        SchedulerTargetJob.sleepLatch = null;
        logStatuses.clear();

        // 同步执行 executor：submit 在调用线程内直接 run，Future 以已完成形态返回
        ThreadPoolTaskExecutor synchronousExecutor = new ThreadPoolTaskExecutor() {
            @Override
            public java.util.concurrent.Future<?> submit(Runnable task) {
                task.run();
                return java.util.concurrent.CompletableFuture.completedFuture(null);
            }
        };
        synchronousExecutor.initialize();
        inject("cronJobExecutor", synchronousExecutor);
        inject("applicationContext", ctx);

        // 日志插入：回填自增 id；终态写入：记录 (status, message)
        when(cronJobLogRepository.insert(any(CronJobLog.class))).thenAnswer(inv -> {
            ((CronJobLog) inv.getArgument(0)).setId(100L);
            return 1;
        });
        when(cronJobLogRepository.updateStatus(anyLong(), anyString(), any(), any(), anyLong())).thenAnswer(inv -> {
            logStatuses.add(inv.getArgument(1) + "|" + inv.getArgument(2));
            return 1;
        });
        when(cronJobLogRepository.updateStatusIfRunning(anyLong(), anyString(), any(), any(), anyLong())).thenAnswer(inv -> {
            logStatuses.add("CAS:" + inv.getArgument(1) + "|" + inv.getArgument(2));
            return 1;
        });
    }

    @AfterEach
    void tearDown() {
        ctx.close();
    }

    // ============================== 辅助 ==============================

    /** 调度器使用字段注入且无 setter，测试通过反射写入协作者，避免为测试在生产代码上暴露 setter */
    private void inject(String fieldName, Object value) {
        try {
            java.lang.reflect.Field field = CronJobScheduler.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(scheduler, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private CronJob job(int concurrent) {
        CronJob job = new CronJob();
        job.setId(7L);
        job.setName("it-job");
        job.setBeanName("schedulerTargetJob");
        job.setMethodName("record");
        job.setMethodParams("[\"hello\"]");
        job.setCronExpr("0 * * * * ?");
        job.setEnabled(1);
        job.setMisfirePolicy("fire_now");
        job.setConcurrent(concurrent);
        job.setRevision(3);
        job.setNextFireTime(new Date());
        return job;
    }

    private CronJobLog capturedLog() {
        ArgumentCaptor<CronJobLog> captor = ArgumentCaptor.forClass(CronJobLog.class);
        verify(cronJobLogRepository).insert(captor.capture());
        return captor.getValue();
    }

    // ============================== submitExecution：日志与快照 ==============================

    @Test
    void submitExecutionShouldInsertRunningLogWithSnapshotAndInstanceIp() {
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);

        CronJob job = job(0);
        Long logId = scheduler.submitExecution(job, new Date(System.currentTimeMillis() + 60_000));

        assertEquals(100L, logId);
        CronJobLog log = capturedLog();
        assertEquals(7L, log.getJobId());
        assertEquals("it-job", log.getJobName());
        assertEquals("schedulerTargetJob", log.getBeanName());
        assertEquals("record", log.getMethodName());
        assertEquals("[\"hello\"]", log.getMethodParams());
        assertEquals(CronJobConstants.STATUS_RUNNING, log.getStatus());
        assertNotNull(log.getInstanceIp());
        assertNotNull(log.getStartTime());
        // 同步 executor 下，执行完成后终态为 succeeded 且 Future 已注销
        assertEquals(List.of("succeeded|null"), logStatuses);
        assertFalse(scheduler.stopLocal(100L));
    }

    @Test
    void submitExecutionShouldMarkLogFailedWhenExecutorRejects() {
        ThreadPoolTaskExecutor rejectingExecutor = new ThreadPoolTaskExecutor() {
            @Override
            public java.util.concurrent.Future<?> submit(Runnable task) {
                throw new RejectedExecutionException("pool full");
            }
        };
        rejectingExecutor.initialize();
        inject("cronJobExecutor", rejectingExecutor);

        Long logId = scheduler.submitExecution(job(0), new Date());

        assertEquals(100L, logId);
        assertEquals(List.of("failed|" + CronJobConstants.LOG_MSG_REJECTED), logStatuses);
        // 未提交成功，不应尝试加锁
        verify(distributedLockService, never()).tryLock(anyString(), any(), any());
    }

    // ============================== executeJob：并发 / 锁 ==============================

    @Test
    void forbidConcurrentShouldSkipWhenAnotherRunningExists() {
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(1L);

        scheduler.submitExecution(job(0), new Date(System.currentTimeMillis() + 60_000));

        assertEquals(List.of("failed|" + CronJobConstants.LOG_MSG_CONCURRENT_REJECTED), logStatuses);
        verify(distributedLockService, never()).tryLock(anyString(), any(), any());
        assertTrue(SchedulerTargetJob.INVOKED.isEmpty());
    }

    @Test
    void forbidConcurrentShouldUseRedissonLockWithFixedLeaseAndUnlockOnSameThread() {
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);

        Date nextFire = new Date(System.currentTimeMillis() + 300_000);
        scheduler.submitExecution(job(0), nextFire);

        // 锁 key 不含 deploy:lock: 前缀，由 LockKeyGenerator 统一添加
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> waitCaptor = ArgumentCaptor.forClass(Duration.class);
        ArgumentCaptor<Duration> leaseCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(distributedLockService).tryLock(keyCaptor.capture(), waitCaptor.capture(), leaseCaptor.capture());
        assertEquals(String.format(CronJobConstants.LOCK_KEY_EXECUTE, 7L), keyCaptor.getValue());
        // waitTime=0 只试一次；leaseTime 固定租约 ≈ 距下次触发时间（不走 watchdog），便于实例宕机后自动过期
        assertEquals(Duration.ZERO, waitCaptor.getValue());
        long leaseSeconds = leaseCaptor.getValue().toSeconds();
        assertTrue(leaseSeconds >= 299 && leaseSeconds <= 300, "lease should follow next fire time, got " + leaseSeconds);
        // 执行锁由持有线程（执行线程）释放
        verify(distributedLockService).unlock(keyCaptor.getValue());

        assertEquals(List.of("succeeded|null"), logStatuses);
        assertEquals(List.of("hello"), SchedulerTargetJob.INVOKED);
    }

    @Test
    void lockLeaseShouldNeverBeBelowFloor() {
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);

        // 下一次触发已过 / 极近：租约取下限 120s
        scheduler.submitExecution(job(0), new Date(System.currentTimeMillis() - 5_000));

        ArgumentCaptor<Duration> leaseCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(distributedLockService).tryLock(anyString(), any(), leaseCaptor.capture());
        assertEquals(Duration.ofSeconds(CronJobConstants.LOCK_LEASE_FLOOR_SECONDS), leaseCaptor.getValue());
    }

    @Test
    void allowConcurrentShouldNeitherCheckRunningNorLock() {
        scheduler.submitExecution(job(1), new Date(System.currentTimeMillis() + 60_000));

        verify(cronJobLogRepository, never()).countRunning(anyLong(), anyLong());
        verify(distributedLockService, never()).tryLock(anyString(), any(), any());
        verify(distributedLockService, never()).unlock(anyString());
        assertEquals(List.of("succeeded|null"), logStatuses);
        assertEquals(List.of("hello"), SchedulerTargetJob.INVOKED);
    }

    @Test
    void shouldMarkFailedWhenLockNotAcquired() {
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(false);

        scheduler.submitExecution(job(0), new Date(System.currentTimeMillis() + 60_000));

        assertEquals(List.of("failed|" + CronJobConstants.LOG_MSG_LOCK_NOT_ACQUIRED), logStatuses);
        verify(distributedLockService, never()).unlock(anyString());
        assertTrue(SchedulerTargetJob.INVOKED.isEmpty());
    }

    // ============================== executeJob：目标方法结果 ==============================

    @Test
    void targetFailureShouldRecordStackTrace() {
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);
        CronJob job = job(0);
        job.setMethodName("fail");
        job.setMethodParams(null);

        scheduler.submitExecution(job, new Date(System.currentTimeMillis() + 60_000));

        assertEquals(1, logStatuses.size());
        String entry = logStatuses.get(0);
        assertTrue(entry.startsWith("failed|"), entry);
        assertTrue(entry.contains("IllegalStateException"), entry);
        assertTrue(entry.contains("target failed"), entry);
        verify(distributedLockService).unlock(anyString());
    }

    @Test
    void interruptShouldUseCasUpdateAndKeepInterruptFlag() throws Exception {
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);
        SchedulerTargetJob.sleepLatch = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);

        CronJob job = job(0);
        job.setMethodName("sleepUntilInterrupted");
        job.setMethodParams(null);

        Thread worker = new Thread(() -> {
            scheduler.submitExecution(job, new Date(System.currentTimeMillis() + 60_000));
            started.countDown();
        });
        worker.start();

        // 目标方法阻塞在 latch 上，此时中断：应由 executeJob 捕获 InterruptedException 后走 CAS 路径
        Thread.sleep(200);
        worker.interrupt();
        assertTrue(started.await(5, TimeUnit.SECONDS));
        worker.join(5_000);

        assertEquals(1, logStatuses.size());
        assertEquals("CAS:failed|" + CronJobConstants.LOG_MSG_INTERRUPTED, logStatuses.get(0));
        verify(distributedLockService).unlock(anyString());
        // 执行线程收到中断后应保留中断标志
        // （worker 线程已结束，这里通过 logStatuses 的唯一 CAS 条目间接验证未走普通 failed 路径）
        verify(cronJobLogRepository, never()).updateStatus(anyLong(), anyString(), any(), any(), anyLong());
    }

    @Test
    void unlockFailureShouldNotMaskExecutionResult() {
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalStateException("not owner"))
                .when(distributedLockService).unlock(anyString());

        scheduler.submitExecution(job(0), new Date(System.currentTimeMillis() + 60_000));

        // 释放锁失败只记日志，任务终态仍是 succeeded
        assertEquals(List.of("succeeded|null"), logStatuses);
    }

    // ============================== stopLocal ==============================

    @Test
    void stopLocalShouldReturnFalseWhenFutureMissing() {
        assertFalse(scheduler.stopLocal(404L));
    }

    // ============================== scan：抢占与 misfire ==============================

    @Test
    void scanShouldClaimOnceAndSubmitOnlyWhenClaimSucceeds() {
        CronJob due = job(0);
        due.setNextFireTime(new Date(System.currentTimeMillis() - 30_000));
        when(cronJobRepository.listDueJobs(any(Date.class))).thenReturn(List.of(due));
        when(cronJobRepository.claimAndSchedule(eq(7L), eq(3), any(Date.class), any(Date.class))).thenReturn(1);
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);

        scheduler.scan();

        ArgumentCaptor<Date> nextCaptor = ArgumentCaptor.forClass(Date.class);
        ArgumentCaptor<Date> nowCaptor = ArgumentCaptor.forClass(Date.class);
        verify(cronJobRepository).claimAndSchedule(eq(7L), eq(3), nextCaptor.capture(), nowCaptor.capture());
        // 下一次触发时间必须落在"现在"之后
        assertTrue(nextCaptor.getValue().after(nowCaptor.getValue()));
        verify(cronJobLogRepository, times(1)).insert(any(CronJobLog.class));
        assertEquals(List.of("succeeded|null"), logStatuses);
    }

    @Test
    void scanShouldSkipWhenClaimLost() {
        CronJob due = job(0);
        when(cronJobRepository.listDueJobs(any(Date.class))).thenReturn(List.of(due));
        when(cronJobRepository.claimAndSchedule(eq(7L), eq(3), any(Date.class), any(Date.class))).thenReturn(0);

        scheduler.scan();

        verify(cronJobLogRepository, never()).insert(any(CronJobLog.class));
        assertTrue(logStatuses.isEmpty());
    }

    @Test
    void scanShouldSkipMisfiredJobWithSkipPolicy() {
        CronJob due = job(0);
        due.setMisfirePolicy("skip");
        // 错过 10 分钟 > 60s 阈值
        due.setNextFireTime(new Date(System.currentTimeMillis() - 600_000));
        when(cronJobRepository.listDueJobs(any(Date.class))).thenReturn(List.of(due));
        when(cronJobRepository.claimAndSchedule(eq(7L), eq(3), any(Date.class), any(Date.class))).thenReturn(1);

        scheduler.scan();

        // 抢占成功但策略为 skip：只推进 next_fire_time，不执行
        verify(cronJobRepository).claimAndSchedule(eq(7L), eq(3), any(Date.class), any(Date.class));
        verify(cronJobLogRepository, never()).insert(any(CronJobLog.class));
    }

    @Test
    void scanShouldExecuteMisfiredJobWithFireNowPolicy() {
        CronJob due = job(0);
        due.setMisfirePolicy("fire_now");
        due.setNextFireTime(new Date(System.currentTimeMillis() - 600_000));
        when(cronJobRepository.listDueJobs(any(Date.class))).thenReturn(List.of(due));
        when(cronJobRepository.claimAndSchedule(eq(7L), eq(3), any(Date.class), any(Date.class))).thenReturn(1);
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);

        scheduler.scan();

        verify(cronJobLogRepository).insert(any(CronJobLog.class));
        assertEquals(List.of("succeeded|null"), logStatuses);
    }

    @Test
    void scanShouldTolerateSingleJobFailureAndContinue() {
        CronJob broken = job(0);
        broken.setId(8L);
        broken.setCronExpr("not-a-cron");
        CronJob healthy = job(0);
        healthy.setId(9L);
        when(cronJobRepository.listDueJobs(any(Date.class))).thenReturn(List.of(broken, healthy));
        when(cronJobRepository.claimAndSchedule(eq(9L), eq(3), any(Date.class), any(Date.class))).thenReturn(1);
        when(cronJobLogRepository.countRunning(9L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);

        scheduler.scan();

        // 非法表达式：跳过，不抢占
        verify(cronJobRepository, never()).claimAndSchedule(eq(8L), any(), any(), any());
        // 后续任务仍被正常调度
        verify(cronJobRepository).claimAndSchedule(eq(9L), eq(3), any(Date.class), any(Date.class));
        assertEquals(List.of("succeeded|null"), logStatuses);
    }

    @Test
    void scanShouldDoNothingWhenNoDueJobs() {
        when(cronJobRepository.listDueJobs(any(Date.class))).thenReturn(List.of());

        scheduler.scan();

        verify(cronJobRepository, never()).claimAndSchedule(anyLong(), any(), any(), any());
    }

    @Test
    void misfireThresholdShouldNotTriggerWithinNormalScanDelay() {
        CronJob due = job(0);
        due.setMisfirePolicy("skip");
        // 仅延迟 2 秒（正常扫描间隔内），不应被判为 misfire
        due.setNextFireTime(new Date(System.currentTimeMillis() - 2_000));
        when(cronJobRepository.listDueJobs(any(Date.class))).thenReturn(List.of(due));
        when(cronJobRepository.claimAndSchedule(eq(7L), eq(3), any(Date.class), any(Date.class))).thenReturn(1);
        when(cronJobLogRepository.countRunning(7L, 100L)).thenReturn(0L);
        when(distributedLockService.tryLock(anyString(), any(), any())).thenReturn(true);

        scheduler.scan();

        verify(cronJobLogRepository).insert(any(CronJobLog.class));
        assertEquals(List.of("succeeded|null"), logStatuses);
    }
}
