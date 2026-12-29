package com.seayang.deploy.common.lock;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LockKeyGeneratorTest {

    @Test
    void shouldPrependPrefixToBusinessKey() {
        LockKeyGenerator generator = new LockKeyGenerator("deploy:lock:");
        assertEquals("deploy:lock:app:order-service", generator.fullKey("app:order-service"));
    }

    @Test
    void shouldTrimAndNotDuplicatePrefix() {
        LockKeyGenerator generator = new LockKeyGenerator("deploy:lock:");
        assertEquals("deploy:lock:app:foo", generator.fullKey("  app:foo  "));
        assertEquals("deploy:lock:app:foo", generator.fullKey("deploy:lock:app:foo"));
    }

    @Test
    void shouldRejectBlankKey() {
        LockKeyGenerator generator = new LockKeyGenerator("deploy:lock:");
        assertThrows(IllegalArgumentException.class, () -> generator.fullKey(null));
        assertThrows(IllegalArgumentException.class, () -> generator.fullKey("   "));
    }

    @Test
    void shouldFallBackToDefaultPrefixWhenNotConfigured() {
        LockKeyGenerator generator = new LockKeyGenerator(null);
        assertEquals(LockProperties.DEFAULT_KEY_PREFIX + "x", generator.fullKey("x"));
        assertEquals(LockProperties.DEFAULT_KEY_PREFIX + "x", new LockKeyGenerator("  ").fullKey("x"));
    }
}
