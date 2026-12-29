package com.seayang.deploy.common.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CronUtils 单元测试：6 位 CRON 表达式校验与下次触发时间计算
 */
class CronUtilsTest {

    private static final ZoneId ZONE = ZoneId.systemDefault();

    @Test
    void isValidShouldAcceptSixFieldExpressions() {
        assertTrue(CronUtils.isValid("0 * * * * ?"));
        assertTrue(CronUtils.isValid("0 0 3 * * ?"));
        assertTrue(CronUtils.isValid("*/5 * * * * *"));
        assertTrue(CronUtils.isValid("0 0 9-18 * * MON-FRI"));
        assertTrue(CronUtils.isValid(" 0 0 3 * * ? "));
    }

    @Test
    void isValidShouldRejectInvalidExpressions() {
        // 5 位（Quartz 风格不含秒）与 7 位（含年）都不被 Spring CronExpression 接受
        assertFalse(CronUtils.isValid("0 * * * *"));
        assertFalse(CronUtils.isValid("* * * * * * *"));
        assertFalse(CronUtils.isValid("60 * * * * ?"));
        assertFalse(CronUtils.isValid("abc"));
        assertFalse(CronUtils.isValid(""));
        assertFalse(CronUtils.isValid("   "));
        assertFalse(CronUtils.isValid(null));
    }

    @Test
    void getNextExecutionShouldReturnFutureInstant() {
        Date next = CronUtils.getNextExecution("0 * * * * ?");

        assertNotNull(next);
        long diffSeconds = (next.getTime() - System.currentTimeMillis()) / 1000;
        // 每分钟整秒触发：距离现在应落在 (0, 60] 秒内
        assertTrue(diffSeconds > 0 && diffSeconds <= 60, "next should be within 60s, got " + diffSeconds);
        assertEquals(0, LocalDateTime.ofInstant(next.toInstant(), ZONE).getSecond());
    }

    @Test
    void getNextExecutionWithBaseShouldStartAfterBase() {
        // 固定基准：2026-12-29 10:30:45
        LocalDateTime base = LocalDateTime.of(2026, 12, 29, 10, 30, 45);
        Date baseDate = Date.from(base.atZone(ZONE).toInstant());

        Date next = CronUtils.getNextExecution("0 0 12 * * ?", baseDate);

        assertNotNull(next);
        LocalDateTime expected = LocalDateTime.of(2026, 12, 29, 12, 0, 0);
        assertEquals(expected, LocalDateTime.ofInstant(next.toInstant(), ZONE));
    }

    @Test
    void getNextExecutionShouldReturnNullForInvalidExpression() {
        assertNull(CronUtils.getNextExecution("not-a-cron"));
        assertNull(CronUtils.getNextExecution(null));
        assertNull(CronUtils.getNextExecution("0 * * * * ?", null));
    }

    @Test
    void getNextExecutionShouldReturnNullWhenNoFurtherMatch() {
        // 只在 2020 年 1 月 1 日触发的表达式，从当前时刻起已无下一次
        assertNull(CronUtils.getNextExecution("0 0 0 1 1 ? 2020"));
    }
}
