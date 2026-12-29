package com.seayang.deploy.common.lock;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 分布式锁配置（application.yml 的 deploy.lock.*）
 */
@Data
@ConfigurationProperties(prefix = "deploy.lock")
public class LockProperties {

    /** 默认锁 key 前缀，与 Redis 中其他 key（缓存、Session 等）隔离 */
    public static final String DEFAULT_KEY_PREFIX = "deploy:lock:";

    /** 默认等待时长：0 表示只试一次 */
    public static final Duration DEFAULT_WAIT_TIME = Duration.ZERO;

    /** 默认等待上限 30s，防止无限等待耗尽线程 */
    public static final Duration DEFAULT_MAX_WAIT_TIME = Duration.ofSeconds(30);

    /** 锁 key 统一前缀，业务侧传入的 key 不含前缀，由 {@link LockKeyGenerator} 自动添加 */
    private String keyPrefix = DEFAULT_KEY_PREFIX;

    /** 默认等待时长；executeWithLock 未显式传 waitTime 时使用 */
    private Duration defaultWaitTime = DEFAULT_WAIT_TIME;

    /** 等待时长上限；显式传入的 waitTime 超过该值时截断为该值并记 warn */
    private Duration maxWaitTime = DEFAULT_MAX_WAIT_TIME;
}
