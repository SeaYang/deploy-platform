package com.seayang.deploy.service.job;

import com.seayang.deploy.common.lock.DistributedLockService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 平台内置的定时任务示例 Bean，供 cron_job 表配置引用，同时作为"任务方法该怎么写"的参考。
 * <p>
 * 约定：
 * <ul>
 *     <li>方法必须是 public，参数类型用 String / Integer / Long / Boolean / Double（由 method_params JSON 数组按位匹配）；</li>
 *     <li>任务方法自己决定是否要加锁：并发由 cron_job.concurrent 控制（跨实例由 Redisson 锁兜底），
 *         如果任务内部还要保护一段非幂等的临界区，再自行调用 {@link DistributedLockService}；</li>
 *     <li>需要支持"手动停止"的任务，应在耗时循环 / 阻塞等待处响应 {@link InterruptedException} 或轮询
 *         {@code Thread.currentThread().isInterrupted()}，否则中断只会设置标志位、不会终止方法。</li>
 * </ul>
 */
@Slf4j
@Component("platformCronJobSample")
public class PlatformCronJobSample {

    @Autowired
    private DistributedLockService distributedLockService;

    /**
     * 无参任务：打印一条心跳日志，并把执行结果写入日志表（由调度器完成）。
     */
    public void heartbeat() {
        log.info("[cron-job] platform heartbeat at {}", LocalDateTime.now());
    }

    /**
     * 带参任务：按 method_params 传入 ["daily", 3, true] 之类的参数，验证反射参数匹配。
     *
     * @param tag      标签，任意字符串
     * @param repeat   重复次数
     * @param verbose  是否打印详细信息
     */
    public void echo(String tag, Integer repeat, Boolean verbose) {
        int times = repeat == null ? 1 : Math.max(repeat, 1);
        for (int i = 1; i <= times; i++) {
            log.info("[cron-job] echo tag={}, round={}/{}{}", tag, i, times,
                    Boolean.TRUE.equals(verbose) ? " (verbose)" : "");
        }
    }

    /**
     * 可中断的耗时任务：睡眠指定毫秒，用于验证"手动停止"（线程中断）链路。
     *
     * @param sleepMillis 睡眠毫秒数
     * @throws InterruptedException 收到中断信号时抛出，调度器据此把日志标记为"任务被中断"
     */
    public void sleep(Long sleepMillis) throws InterruptedException {
        long ms = sleepMillis == null ? 1000L : sleepMillis;
        log.info("[cron-job] sleep start, {}ms", ms);
        Thread.sleep(ms);
        log.info("[cron-job] sleep done");
    }

    /**
     * 必定失败的任务：抛出运行时异常，用于验证失败日志与异常堆栈记录。
     */
    public void fail() {
        throw new IllegalStateException("sample job failed on purpose");
    }

    /**
     * 演示任务内部自行加锁：对一段非幂等的临界区用 Redisson 锁保护（与 cron_job.concurrent 的执行锁是两把不同的锁）。
     *
     * @param key 临界区业务 key
     */
    public void lockedTask(String key) {
        distributedLockService.executeWithLockVoid("cron-job:sample:" + key, () ->
                log.info("[cron-job] locked sample task under key={}", key));
    }
}
