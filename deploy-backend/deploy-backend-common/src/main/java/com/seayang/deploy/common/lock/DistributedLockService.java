package com.seayang.deploy.common.lock;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * 分布式锁服务（Redisson RLock 封装）。
 *
 * <p>全部入参 / 返回为 JDK 类型，不透出 {@code RLock} / {@code RedissonClient}，将来更换实现只改一处。</p>
 *
 * <p>使用优先级（见设计文档 7 章）：{@code executeWithLock} / {@code executeWithLockVoid} &gt;
 * {@code @DistributedLock} &gt; 手动 {@code tryLock / unlock}。手动方式漏写 finally 的后果不是"30s 后自动释放"，
 * 而是<b>锁永不释放</b>：watchdog 由进程级调度器驱动，线程结束不会取消续期。</p>
 *
 * <p>三种获取语义：</p>
 * <ul>
 *     <li>{@code tryLock(key)}：只试一次，拿不到立即返回 false；</li>
 *     <li>{@code tryLock(key, waitTime)}：最多等待 waitTime，基于 Pub/Sub 事件驱动等待，不轮询；</li>
 *     <li>{@code tryLock(key, waitTime, leaseTime)}：固定租约，到期自动过期，无 watchdog。</li>
 * </ul>
 *
 * <p>Redis 不可用时 fail-fast：{@code tryLock} 抛 {@code RedisException}，{@code executeWithLock} 包装为
 * {@link LockAcquisitionException}，拒绝执行受保护的操作，不静默放行。</p>
 */
public interface DistributedLockService {

    /** 只试一次，不等待。成功后调用方必须调用 {@link #unlock(String)} */
    boolean tryLock(String key);

    /** 最多等待 waitTime。成功后调用方必须调用 {@link #unlock(String)} */
    boolean tryLock(String key, Duration waitTime);

    /** 固定租约：最多等 waitTime，持有 leaseTime 后自动过期（无 watchdog）。成功后调用方必须调用 {@link #unlock(String)} */
    boolean tryLock(String key, Duration waitTime, Duration leaseTime);

    /**
     * 释放当前线程持有的锁。非持有者调用抛 {@link IllegalStateException}（手动路径下几乎总是代码缺陷）。
     * 解锁失败只记 error 日志、不抛异常（Redisson 在发 unlock 命令前已取消 watchdog 续期，锁会在 ≤ 一个租约内过期）。
     */
    void unlock(String key);

    /** 当前线程是否持有。注意走的是 HEXISTS 读命令，结果受 Redisson readMode 影响 */
    boolean isHeldByCurrentThread(String key);

    /** 推荐入口：按默认等待时长自动加锁 / 释放，拿不到锁抛 {@link LockAcquisitionException}；业务异常原样抛出 */
    <T> T executeWithLock(String key, Supplier<T> action);

    /** 自动加锁 / 释放，最多等待 waitTime；拿不到锁抛 {@link LockAcquisitionException}，业务异常原样抛出 */
    <T> T executeWithLock(String key, Duration waitTime, Supplier<T> action);

    /** 自动加锁 / 释放，固定租约 leaseTime；拿不到锁抛 {@link LockAcquisitionException}，业务异常原样抛出 */
    <T> T executeWithLock(String key, Duration waitTime, Duration leaseTime, Supplier<T> action);

    /** 无返回值版本。单独命名以避免 Supplier / Runnable 重载在方法引用、void lambda 上的歧义 */
    void executeWithLockVoid(String key, Runnable action);

    void executeWithLockVoid(String key, Duration waitTime, Runnable action);

    void executeWithLockVoid(String key, Duration waitTime, Duration leaseTime, Runnable action);
}
