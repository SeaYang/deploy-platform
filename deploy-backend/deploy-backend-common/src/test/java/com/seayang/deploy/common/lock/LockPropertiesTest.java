package com.seayang.deploy.common.lock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link LockProperties} 绑定测试：确认 yml 中 {@code deploy.lock.*} 的 Duration 写法（{@code 0s} / {@code 30s}）能正确绑定。
 */
class LockPropertiesTest {

    @Test
    void defaultsShouldMatchDesignDecisions() {
        LockProperties props = new LockProperties();

        assertEquals("deploy:lock:", props.getKeyPrefix());
        assertEquals(Duration.ZERO, props.getDefaultWaitTime(), "默认等待 0（只试一次，C5）");
        assertEquals(Duration.ofSeconds(30), props.getMaxWaitTime(), "等待上限 30s（C8）");
    }

    @Test
    void binderShouldBindDurationsFromYamlStyleValues() {
        Map<String, Object> map = new HashMap<>();
        map.put("deploy.lock.key-prefix", "custom:lock:");
        map.put("deploy.lock.default-wait-time", "2s");
        map.put("deploy.lock.max-wait-time", "45s");

        LockProperties props = new Binder(new MapConfigurationPropertySource(map))
                .bind("deploy.lock", LockProperties.class)
                .get();

        assertEquals("custom:lock:", props.getKeyPrefix());
        assertEquals(Duration.ofSeconds(2), props.getDefaultWaitTime());
        assertEquals(Duration.ofSeconds(45), props.getMaxWaitTime());
    }
}
