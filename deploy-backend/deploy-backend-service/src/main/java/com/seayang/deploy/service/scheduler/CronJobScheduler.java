package com.seayang.deploy.service.scheduler;

import com.seayang.deploy.common.constants.CronJobConstants;
import com.seayang.deploy.common.enums.MisfirePolicyEnum;
import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.common.lock.DistributedLockService;
import com.seayang.deploy.common.util.CronUtils;
import com.seayang.deploy.common.util.IpUtils;
import com.seayang.deploy.dao.entity.CronJob;
import com.seayang.deploy.dao.entity.CronJobLog;
import com.seayang.deploy.dao.repository.CronJobLogRepository;
import com.seayang.deploy.dao.repository.CronJobRepository;
import com.seayang.deploy.service.util.JobInvokeUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;

/**
 * 定时任务调度器。
 * <p>
 * 单实例内以固定频率扫描到期任务；多实例部署下通过 cron_job.revision 乐观锁抢占，
 * 保证同一次触发只会被一个实例执行；执行期间通过 {@link DistributedLockService}（Redisson）做互斥兜底。
 * <p>
 * <b>与 DB 锁实现的差异</b>：Redisson 的 {@code RLock} 由<b>持有线程</b>解锁、不支持"任意实例凭 token 解锁"，
 * 因此执行锁必须在执行线程内加锁 / 解锁；跨实例"停止任务"只能中断线程，锁由执行线程的 finally
 * 或租约到期释放。锁一律使用<b>固定租约</b>（不走 watchdog），实例宕机时锁才能自动过期。
 */
@Slf4j
@Component
public class CronJobScheduler {

    /** 错过阈值（毫秒）：超过该时长才判定为"错过"，避免把扫描间隔内的正常延迟误判为 misfire */
    private static final long MISFIRE_THRESHOLD_MS = 60_000L;

    /** 扫描时最多尝试计算下一次触发时间的次数，防止非法 / 极端表达式导致死循环 */
    private static final int MAX_NEXT_FIRE_ATTEMPTS = 1000;

    @Autowired
    private CronJobRepository cronJobRepository;

    @Autowired
    private CronJobLogRepository cronJobLogRepository;

    @Autowired
    private DistributedLockService distributedLockService;

    @Autowired
    @Qualifier("cronJobExecutor")
    private ThreadPoolTaskExecutor cronJobExecutor;

    @Autowired
    private ApplicationContext applicationContext;

    /** logId -> Future，仅用于本实例内"停止任务"（跨实例停止走 InternalHttpClient 通知目标实例） */
    private final ConcurrentHashMap<Long, Future<?>> runningFutures = new ConcurrentHashMap<>();

    /**
     * 每秒扫描到期任务（上次执行结束后等 1 秒）
     */
    @Scheduled(fixedDelay = 1000)
    public void scan() {
        List<CronJob> dueJobs = cronJobRepository.listDueJobs(new Date());
        if (dueJobs.isEmpty()) {
            return;
        }
        for (CronJob job : dueJobs) {
            try {
                scanOne(job);
            } catch (Exception e) {
                log.error("扫描处理任务异常: jobId={}, name={}", job.getId(), job.getName(), e);
            }
        }
    }

    private void scanOne(CronJob job) {
        Date now = new Date();
        // 以本次到期的 next_fire_time 为基准计算下一次，保证触发序列不"漂移"；
        // 若表达式过于密集（下一次仍 <= now），继续向后推，直到落在未来，避免同一次扫描内重复触发
        Date nextFireTime = CronUtils.getNextExecution(job.getCronExpr(), now);
        int attempts = 0;
        while (nextFireTime != null && !nextFireTime.after(now) && attempts++ < MAX_NEXT_FIRE_ATTEMPTS) {
            nextFireTime = CronUtils.getNextExecution(job.getCronExpr(), nextFireTime);
        }
        if (nextFireTime == null) {
            log.warn("任务CRON表达式无法计算下次执行时间，跳过: jobId={}, cronExpr={}", job.getId(), job.getCronExpr());
            return;
        }

        // CAS 抢占：只有抢占成功（受影响行数>0）的实例才会执行本次触发
        int affected = cronJobRepository.claimAndSchedule(job.getId(), job.getRevision(), nextFireTime, now);
        if (affected == 0) {
            return;
        }

        if (MisfirePolicyEnum.SKIP.getCode().equals(job.getMisfirePolicy()) && isMisfired(job)) {
            log.warn("任务错过执行时间且策略为skip，跳过本次触发: jobId={}, name={}", job.getId(), job.getName());
            return;
        }

        submitExecution(job, nextFireTime);
    }

    private boolean isMisfired(CronJob job) {
        Date originalNextFireTime = job.getNextFireTime();
        return originalNextFireTime != null
                && System.currentTimeMillis() - originalNextFireTime.getTime() > MISFIRE_THRESHOLD_MS;
    }

    /**
     * 提交一次任务执行：先写入 running 状态的执行日志，再提交线程池异步执行，并登记 Future 供本实例停止使用。
     * 调度扫描（{@link #scan()}）与手动触发（CronJobService#triggerManually）共用此方法。
     *
     * @param job          任务定义
     * @param nextFireTime 本次触发对应的下一次触发时间，用于估算执行锁租约
     * @return 执行日志ID
     */
    public Long submitExecution(CronJob job, Date nextFireTime) {
        CronJobLog jobLog = new CronJobLog();
        jobLog.setJobId(job.getId());
        jobLog.setJobName(job.getName());
        jobLog.setBeanName(job.getBeanName());
        jobLog.setMethodName(job.getMethodName());
        jobLog.setMethodParams(job.getMethodParams());
        jobLog.setStatus(CronJobConstants.STATUS_RUNNING);
        jobLog.setInstanceIp(IpUtils.getLocalIp());
        jobLog.setStartTime(new Date());
        cronJobLogRepository.insert(jobLog);

        try {
            Future<?> future = cronJobExecutor.submit(() -> executeJob(job, nextFireTime, jobLog));
            runningFutures.put(jobLog.getId(), future);
        } catch (RejectedExecutionException e) {
            // 线程池已打满（拒绝策略为丢弃）：日志不能停留在 running，否则会永久阻塞该任务的并发校验
            finishLog(jobLog, CronJobConstants.STATUS_FAILED, CronJobConstants.LOG_MSG_REJECTED);
            log.warn("定时任务执行线程池已满，本次触发未执行: jobId={}, logId={}", job.getId(), jobLog.getId());
        }
        return jobLog.getId();
    }

    private void executeJob(CronJob job, Date nextFireTime, CronJobLog jobLog) {
        try {
            if (isForbidConcurrent(job) && cronJobLogRepository.countRunning(job.getId(), jobLog.getId()) > 0) {
                finishLog(jobLog, CronJobConstants.STATUS_FAILED, CronJobConstants.LOG_MSG_CONCURRENT_REJECTED);
                return;
            }

            String lockKey = String.format(CronJobConstants.LOCK_KEY_EXECUTE, job.getId());
            if (isForbidConcurrent(job) && !tryExecuteLock(lockKey, nextFireTime)) {
                finishLog(jobLog, CronJobConstants.STATUS_FAILED, CronJobConstants.LOG_MSG_LOCK_NOT_ACQUIRED);
                return;
            }

            try {
                JobInvokeUtil.invokeMethod(applicationContext, job.getBeanName(), job.getMethodName(), job.getMethodParams());
                finishLog(jobLog, CronJobConstants.STATUS_SUCCEEDED, null);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                // 可能已被"手动停止"路径 CAS 写过终态，这里只做兜底（CAS 会因状态已非 running 而不生效）
                cronJobLogRepository.updateStatusIfRunning(jobLog.getId(), CronJobConstants.STATUS_FAILED,
                        CronJobConstants.LOG_MSG_INTERRUPTED, new Date(), costMs(jobLog));
            } catch (Exception e) {
                finishLog(jobLog, CronJobConstants.STATUS_FAILED, ExceptionUtils.getStackTrace(e));
            } finally {
                if (isForbidConcurrent(job)) {
                    unlockQuietly(lockKey);
                }
            }
        } finally {
            runningFutures.remove(jobLog.getId());
        }
    }

    private static boolean isForbidConcurrent(CronJob job) {
        return !Integer.valueOf(1).equals(job.getConcurrent());
    }

    /**
     * 获取执行锁（Redisson，固定租约）。
     * <p>
     * 租约取"距下一次触发时间"与 {@link CronJobConstants#LOCK_LEASE_FLOOR_SECONDS} 的较大值：
     * 任务执行时间不会超过触发间隔（否则下一次触发会被并发校验拦住），锁到期能覆盖最坏情况；
     * 设下限是为了覆盖触发间隔极短的任务，避免锁在执行中途过期。
     * <p>
     * Redis 不可用时 Redisson 会抛 {@link BusinessException}（fail-fast），这里记日志并视为"未获锁"，
     * 让该次执行以 failed 落日志，而不是把异常吞在线程池里、日志永远停留在 running。
     */
    private boolean tryExecuteLock(String lockKey, Date nextFireTime) {
        long leaseSeconds = Math.max(
                (nextFireTime.getTime() - System.currentTimeMillis()) / 1000,
                CronJobConstants.LOCK_LEASE_FLOOR_SECONDS);
        try {
            return distributedLockService.tryLock(lockKey, Duration.ZERO, Duration.ofSeconds(leaseSeconds));
        } catch (BusinessException e) {
            log.error("获取定时任务执行锁失败, key={}, lease={}s, cause={}", lockKey, leaseSeconds, e.getMessage());
            return false;
        }
    }

    /** 执行锁必须由持有线程（即当前执行线程）释放；释放失败只记日志，锁会在租约内自动过期 */
    private void unlockQuietly(String lockKey) {
        try {
            distributedLockService.unlock(lockKey);
        } catch (RuntimeException e) {
            log.error("释放定时任务执行锁失败, key={}, 锁将在租约内自动过期, cause={}", lockKey, e.getMessage());
        }
    }

    private void finishLog(CronJobLog jobLog, String status, String message) {
        cronJobLogRepository.updateStatus(jobLog.getId(), status, message, new Date(), costMs(jobLog));
    }

    private static long costMs(CronJobLog jobLog) {
        return System.currentTimeMillis() - jobLog.getStartTime().getTime();
    }

    /**
     * 本实例停止任务：通过 logId 找到对应 Future 并中断执行线程。
     * 找不到 Future（任务已结束 / 进程重启后 Future 已丢失）时返回 false。
     */
    public boolean stopLocal(Long logId) {
        Future<?> future = runningFutures.get(logId);
        return future != null && future.cancel(true);
    }
}
