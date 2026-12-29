package com.seayang.deploy.common.lock;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.TimeUnit;

/**
 * 注解式分布式锁，底层由 {@link LockAspect} 拦截，通过 {@link DistributedLockService} 加锁 / 释放。
 *
 * <p>常规方法级加锁用注解最简洁；复杂流程（条件分支、锁内再决策）请用编程式
 * {@code DistributedLockService#executeWithLock}。</p>
 *
 * <p>典型用法：</p>
 * <pre>
 * &#64;DistributedLock(key = "app:#{#appName}", waitTime = 5, description = "更新应用")
 * public void updateApp(String appName, ...) { ... }
 * </pre>
 *
 * <p>与 {@code @Transactional} 同时使用时，{@link LockAspect} 的 order 小于事务切面，
 * 保证加锁 → 开事务 → 业务 → 提交 → 解锁的顺序。</p>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface DistributedLock {

    /** 锁 key（不含全局前缀），支持 SpEL，如 "app:#{#appName}" */
    String key();

    /** 最多等待时长，默认 0（只试一次） */
    long waitTime() default 0;

    /** 时间单位 */
    TimeUnit timeUnit() default TimeUnit.SECONDS;

    /** 固定租约，默认 -1 表示 watchdog 自动续期 */
    long leaseTime() default -1;

    /** 描述，用于日志 */
    String description() default "";
}
