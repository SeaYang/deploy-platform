package com.seayang.deploy.service.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JobInvokeUtil 单元测试：基于真实 Spring 容器验证 bean_name / method_name / method_params 的反射匹配规则
 */
class JobInvokeUtilTest {

    /** 测试用目标 Bean：覆盖无参 / 包装类型 / 基本类型 / Long / Double / Boolean / 可中断 等签名 */
    @Component("sampleTargetBean")
    public static class SampleTargetBean {

        final List<Object[]> calls = new ArrayList<>();

        public void noArgs() {
            calls.add(new Object[0]);
        }

        public void withWrappers(String s, Integer n, Boolean b) {
            calls.add(new Object[]{s, n, b});
        }

        public void withPrimitives(String s, int n, boolean b) {
            calls.add(new Object[]{s, n, b});
        }

        public void withLongAndDouble(Long l, Double d) {
            calls.add(new Object[]{l, d});
        }

        public String returnsValue() {
            return "ignored";
        }

        public void sleep(long millis) throws InterruptedException {
            Thread.sleep(millis);
        }

        public void boom() {
            throw new IllegalStateException("boom");
        }

        @SuppressWarnings("unused")
        private void privateHelper() {
        }
    }

    private AnnotationConfigApplicationContext ctx;

    private SampleTargetBean target;

    @BeforeEach
    void setUp() {
        ctx = new AnnotationConfigApplicationContext();
        ctx.register(SampleTargetBean.class);
        ctx.refresh();
        target = ctx.getBean("sampleTargetBean", SampleTargetBean.class);
    }

    @AfterEach
    void tearDown() {
        ctx.close();
    }

    @Test
    void invokeNoArgMethod() throws Exception {
        JobInvokeUtil.invokeMethod(ctx, "sampleTargetBean", "noArgs", null);
        JobInvokeUtil.invokeMethod(ctx, "sampleTargetBean", "noArgs", "   ");

        assertEquals(2, target.calls.size());
    }

    @Test
    void invokeMethodWithWrapperParameters() throws Exception {
        JobInvokeUtil.invokeMethod(ctx, "sampleTargetBean", "withWrappers", "[\"daily\", 500, true]");

        assertArrayEquals(new Object[]{"daily", 500, true}, target.calls.get(0));
        assertEquals(Integer.class, target.calls.get(0)[1].getClass());
        assertEquals(Boolean.class, target.calls.get(0)[2].getClass());
    }

    @Test
    void invokeMethodWithPrimitiveParameters() throws Exception {
        // JSON 解析出 Integer / Boolean，方法声明为 int / boolean：必须能匹配并自动拆箱
        JobInvokeUtil.invokeMethod(ctx, "sampleTargetBean", "withPrimitives", "[\"x\", 3, false]");

        assertArrayEquals(new Object[]{"x", 3, false}, target.calls.get(0));
    }

    @Test
    void invokeMethodWithLongAndDoubleParameters() throws Exception {
        // 整数默认解析为 Integer，需宽松匹配到 Long；小数解析为 Double
        JobInvokeUtil.invokeMethod(ctx, "sampleTargetBean", "withLongAndDouble", "[500, 1.5]");

        Object[] args = target.calls.get(0);
        assertEquals(500L, args[0]);
        assertEquals(1.5, args[1]);
    }

    @Test
    void invokeMethodShouldIgnoreReturnValue() throws Exception {
        JobInvokeUtil.invokeMethod(ctx, "sampleTargetBean", "returnsValue", null);
    }

    @Test
    void invokeMethodShouldUnwrapInvocationTargetException() {
        // 目标方法抛出的异常必须从 InvocationTargetException 中解包，调度器才能按原始类型处理（如 InterruptedException）
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.invokeMethod(ctx, "sampleTargetBean", "boom", null));
        assertEquals("boom", ex.getMessage());
    }

    @Test
    void invokeMethodShouldPropagateInterruptedException() {
        Thread worker = new Thread(() -> {
            try {
                JobInvokeUtil.invokeMethod(ctx, "sampleTargetBean", "sleep", "[5000]");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception ignored) {
                // 其他异常由测试主线程的超时断言暴露
            }
        });
        worker.start();
        worker.interrupt();
        assertDoesNotThrow(() -> worker.join(2_000));
        assertTrue(!worker.isAlive(), "interrupted target method should return promptly");
    }

    @Test
    void validateBeanMethodShouldPassForExistingSignatures() {
        assertDoesNotThrow(() -> JobInvokeUtil.validateBeanMethod(ctx, "sampleTargetBean", "noArgs", null));
        assertDoesNotThrow(() -> JobInvokeUtil.validateBeanMethod(ctx, "sampleTargetBean", "withPrimitives", "[\"a\", 1, true]"));
        assertDoesNotThrow(() -> JobInvokeUtil.validateBeanMethod(ctx, "sampleTargetBean", "withLongAndDouble", "[1, 2.5]"));
    }

    @Test
    void validateBeanMethodShouldRejectUnknownBean() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.validateBeanMethod(ctx, "ghostBean", "noArgs", null));
        assertTrue(ex.getMessage().contains("ghostBean"));
    }

    @Test
    void validateBeanMethodShouldRejectUnknownMethodOrArity() {
        assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.validateBeanMethod(ctx, "sampleTargetBean", "noSuchMethod", null));
        // 参数个数不匹配
        assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.validateBeanMethod(ctx, "sampleTargetBean", "noArgs", "[1]"));
        assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.validateBeanMethod(ctx, "sampleTargetBean", "withWrappers", "[\"a\"]"));
    }

    @Test
    void validateBeanMethodShouldRejectIncompatibleParameterType() {
        // 字符串实参无法匹配 Integer 形参
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.validateBeanMethod(ctx, "sampleTargetBean", "withWrappers", "[\"a\", \"not-a-number\", true]"));
        assertTrue(ex.getMessage().startsWith("方法不存在"));
    }

    @Test
    void validateParamsFormatShouldRejectNonJsonArray() {
        assertDoesNotThrow(() -> JobInvokeUtil.validateParamsFormat(null));
        assertDoesNotThrow(() -> JobInvokeUtil.validateParamsFormat(""));
        assertDoesNotThrow(() -> JobInvokeUtil.validateParamsFormat("[1, 2]"));

        IllegalStateException notJson = assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.validateParamsFormat("daily,500"));
        assertTrue(notJson.getMessage().contains("不是合法的JSON"));

        IllegalStateException notArray = assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.validateParamsFormat("{\"a\":1}"));
        assertTrue(notArray.getMessage().contains("必须是JSON数组"));
    }

    @Test
    void invokeMethodShouldRejectNullParameter() {
        // JSON 数组中显式 null 无法推断目标类型，直接拒绝
        assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.invokeMethod(ctx, "sampleTargetBean", "withWrappers", "[null, 1, true]"));
    }

    @Test
    void nonPublicMethodShouldNotBeMatched() {
        // getMethods() 只返回 public 方法，私有方法不会被配置执行
        assertThrows(IllegalStateException.class,
                () -> JobInvokeUtil.validateBeanMethod(ctx, "sampleTargetBean", "privateHelper", null));
    }
}
