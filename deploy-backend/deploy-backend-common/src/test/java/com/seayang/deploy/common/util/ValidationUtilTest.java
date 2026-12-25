package com.seayang.deploy.common.util;

import com.seayang.deploy.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 入参通用校验工具测试
 */
class ValidationUtilTest {

    @Test
    void requireTextShouldTrimAndReturn() {
        assertEquals("order-service", ValidationUtil.requireText("  order-service ", "必填"));
        assertEquals("abc", ValidationUtil.requireText("abc", "必填"));
    }

    @Test
    void requireTextShouldRejectBlank() {
        assertThrows(BusinessException.class, () -> ValidationUtil.requireText(null, "必填"));
        assertThrows(BusinessException.class, () -> ValidationUtil.requireText("", "必填"));
        assertThrows(BusinessException.class, () -> ValidationUtil.requireText("   ", "必填"));
    }

    @Test
    void normalizeNullableShouldConvertBlankToNull() {
        assertNull(ValidationUtil.normalizeNullable(null));
        assertNull(ValidationUtil.normalizeNullable(""));
        assertNull(ValidationUtil.normalizeNullable("   "));
        assertEquals("Java", ValidationUtil.normalizeNullable("  Java "));
    }

    @Test
    void checkMaxLengthShouldRejectOverLength() {
        ValidationUtil.checkMaxLength("a".repeat(200), 200, "超长 %d");
        assertThrows(BusinessException.class,
                () -> ValidationUtil.checkMaxLength("a".repeat(201), 200, "超长 %d"));
        // null 不参与长度校验
        ValidationUtil.checkMaxLength(null, 200, "超长 %d");
    }

    @Test
    void checkBusinessKeyShouldTrimAndValidate() {
        assertEquals("k8s-hz-a-prod-01",
                ValidationUtil.checkBusinessKey(" k8s-hz-a-prod-01 ", "必填", "超长 %d"));
        assertThrows(BusinessException.class,
                () -> ValidationUtil.checkBusinessKey("a".repeat(201), "必填", "超长 %d"));
        assertThrows(BusinessException.class,
                () -> ValidationUtil.checkBusinessKey(" ", "必填", "超长 %d"));
    }
}
