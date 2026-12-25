package com.seayang.deploy.common.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * K8s Quantity 格式校验测试（决策 R7：只做基本格式校验，不做数值转换）
 */
class QuantityUtilTest {

    @Test
    void validCpuQuantities() {
        // 整数核数
        assertTrue(QuantityUtil.isValidQuantity("2"));
        assertTrue(QuantityUtil.isValidQuantity("0"));
        // 毫核
        assertTrue(QuantityUtil.isValidQuantity("500m"));
        assertTrue(QuantityUtil.isValidQuantity("1000m"));
        // 小数核
        assertTrue(QuantityUtil.isValidQuantity("0.5"));
        assertTrue(QuantityUtil.isValidQuantity(".5"));
        assertTrue(QuantityUtil.isValidQuantity("1."));
        // 带正负号
        assertTrue(QuantityUtil.isValidQuantity("+2"));
        assertTrue(QuantityUtil.isValidQuantity("-1"));
    }

    @Test
    void validMemoryQuantities() {
        // 二进制后缀
        assertTrue(QuantityUtil.isValidQuantity("512Mi"));
        assertTrue(QuantityUtil.isValidQuantity("2Gi"));
        assertTrue(QuantityUtil.isValidQuantity("1Ki"));
        assertTrue(QuantityUtil.isValidQuantity("1Ti"));
        assertTrue(QuantityUtil.isValidQuantity("1Pi"));
        assertTrue(QuantityUtil.isValidQuantity("1Ei"));
        // 十进制后缀（k 小写，其余大写；m/u/n 小写）
        assertTrue(QuantityUtil.isValidQuantity("512M"));
        assertTrue(QuantityUtil.isValidQuantity("1G"));
        assertTrue(QuantityUtil.isValidQuantity("1T"));
        assertTrue(QuantityUtil.isValidQuantity("1P"));
        assertTrue(QuantityUtil.isValidQuantity("1E"));
        assertTrue(QuantityUtil.isValidQuantity("1k"));
        assertTrue(QuantityUtil.isValidQuantity("5n"));
        assertTrue(QuantityUtil.isValidQuantity("5u"));
        // 指数记法
        assertTrue(QuantityUtil.isValidQuantity("1e3"));
        assertTrue(QuantityUtil.isValidQuantity("5E-2"));
        assertTrue(QuantityUtil.isValidQuantity("1.5e+2"));
    }

    @Test
    void validQuantitiesAreTrimmed() {
        assertTrue(QuantityUtil.isValidQuantity(" 500m "));
        assertTrue(QuantityUtil.isValidQuantity("2Gi\n"));
    }

    @Test
    void invalidQuantities() {
        // 空 / null
        assertFalse(QuantityUtil.isValidQuantity(null));
        assertFalse(QuantityUtil.isValidQuantity(""));
        assertFalse(QuantityUtil.isValidQuantity("   "));
        // 后缀重复或位置错误
        assertFalse(QuantityUtil.isValidQuantity("500mm"));
        assertFalse(QuantityUtil.isValidQuantity("m500"));
        assertFalse(QuantityUtil.isValidQuantity("2Gi3"));
        // 大小写敏感：Ki 不能写成 ki / KI；k 不能写成 K 以外的形式
        assertFalse(QuantityUtil.isValidQuantity("2ki"));
        assertFalse(QuantityUtil.isValidQuantity("2KI"));
        assertFalse(QuantityUtil.isValidQuantity("2gi"));
        // 非法字符
        assertFalse(QuantityUtil.isValidQuantity("abc"));
        assertFalse(QuantityUtil.isValidQuantity("1.2.3"));
        assertFalse(QuantityUtil.isValidQuantity("1.."));
        assertFalse(QuantityUtil.isValidQuantity("1e"));
        assertFalse(QuantityUtil.isValidQuantity("e3"));
        // 指数与后缀不能同时出现
        assertFalse(QuantityUtil.isValidQuantity("1e3Mi"));
        // 缺少数值
        assertFalse(QuantityUtil.isValidQuantity("+"));
        assertFalse(QuantityUtil.isValidQuantity("-"));
        assertFalse(QuantityUtil.isValidQuantity("."));
    }
}
