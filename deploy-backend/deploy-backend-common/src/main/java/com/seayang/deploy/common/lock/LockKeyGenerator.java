package com.seayang.deploy.common.lock;

/**
 * 锁 key 规范化：为业务 key 拼接统一前缀。
 *
 * <p>业务侧按 {@code {业务域}:{标识}} 传 key（如 {@code app:order-service}），不含前缀；
 * 最终写入 Redis 的 key 为 {@code deploy:lock:app:order-service}。</p>
 *
 * <p>注意：Redisson 自身在 unlock 时会写少量 {@code redisson_unlock_latch:*} 短 TTL 辅助 key，
 * 不带该前缀；按前缀做监控 / 清理时不要遗漏。</p>
 */
public class LockKeyGenerator {

    private final String keyPrefix;

    public LockKeyGenerator(String keyPrefix) {
        this.keyPrefix = keyPrefix == null || keyPrefix.isBlank() ? LockProperties.DEFAULT_KEY_PREFIX : keyPrefix;
    }

    /**
     * 返回带全局前缀的完整锁 key。
     *
     * @param key 业务 key（不含前缀），不能为空白
     * @return 完整 key
     * @throws IllegalArgumentException key 为空白
     */
    public String fullKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("分布式锁 key 不能为空");
        }
        String trimmed = key.trim();
        if (trimmed.startsWith(keyPrefix)) {
            return trimmed;
        }
        return keyPrefix + trimmed;
    }
}
