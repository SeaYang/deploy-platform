package com.seayang.deploy.common.lock;

import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 分布式锁装配。
 *
 * <p>{@link RedissonClient} 由 {@code redisson-spring-boot-starter} 按 {@code spring.data.redis.*}
 * （单机 / 哨兵 / Cluster）或 {@code spring.redis.redisson.config} 自动装配，这里不自行构造，
 * 以免绕过 starter 的连接工厂装配与健康检查。</p>
 *
 * <p>所有 Bean 均 {@code ConditionalOnMissingBean}，业务侧可按需覆盖。</p>
 */
@Configuration
@EnableConfigurationProperties(LockProperties.class)
public class LockAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public LockKeyGenerator lockKeyGenerator(LockProperties properties) {
        return new LockKeyGenerator(properties.getKeyPrefix());
    }

    @Bean
    @ConditionalOnMissingBean(DistributedLockService.class)
    public DistributedLockService distributedLockService(RedissonClient redissonClient, LockKeyGenerator keyGenerator,
                                                         LockProperties properties) {
        return new RedissonDistributedLockService(redissonClient, keyGenerator, properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public LockAspect lockAspect(DistributedLockService lockService) {
        return new LockAspect(lockService);
    }
}
