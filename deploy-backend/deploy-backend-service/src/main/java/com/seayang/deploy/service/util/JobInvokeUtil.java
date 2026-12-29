package com.seayang.deploy.service.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationContext;
import org.springframework.util.ClassUtils;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 反射调用 Spring Bean 方法的工具类，供定时任务执行时按 bean_name / method_name / method_params 反射调用目标方法。
 * <p>
 * 参数格式为 JSON 数组（如 {@code ["daily", 500, true]}），解析后按目标方法的参数类型自动匹配。
 * 数字按 "能装进 int 用 Integer，否则 Long" 的规则映射，小数映射为 Double，与前端 / JSON 的直觉一致。
 * <p>
 * <b>权限说明</b>：本工具类不做 bean_name 白名单或调用权限校验——任何在 Spring 容器中可被
 * {@code applicationContext.getBean(beanName)} 取到的 Bean 及其 public 方法都可以被配置执行。
 * 定时任务接口需登录态，这是当前阶段的已知取舍，非遗漏。
 */
public final class JobInvokeUtil {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JobInvokeUtil() {
    }

    /**
     * 反射调用 Spring Bean 方法。
     *
     * @param ctx          Spring ApplicationContext
     * @param beanName     Bean 名称
     * @param methodName   方法名称
     * @param methodParams 方法参数 JSON 数组字符串，如 ["daily", 500, true]；无参传 null / 空字符串
     * @throws Exception 目标方法执行过程中抛出的异常（已从 {@link InvocationTargetException} 中解包，
     *                    以便调用方能按原始异常类型精确处理，例如 InterruptedException）
     */
    public static void invokeMethod(ApplicationContext ctx, String beanName,
                                    String methodName, String methodParams) throws Exception {
        Object bean = resolveBean(ctx, beanName);
        Object[] paramValues = parseParamValues(methodParams);
        Method method = resolveMethod(bean.getClass(), beanName, methodName, paramValues);
        try {
            method.invoke(bean, paramValues);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw e;
        }
    }

    /**
     * 仅校验 Bean 和方法是否存在（不实际调用），供新增 / 编辑任务时做前置校验。
     *
     * @throws IllegalStateException Bean 不存在、参数不是 JSON 数组，或找不到匹配的方法签名
     */
    public static void validateBeanMethod(ApplicationContext ctx, String beanName,
                                          String methodName, String methodParams) {
        Object bean = resolveBean(ctx, beanName);
        Object[] paramValues = parseParamValues(methodParams);
        resolveMethod(bean.getClass(), beanName, methodName, paramValues);
    }

    /**
     * 仅校验方法参数字符串是否为合法的 JSON 数组（不解析 Bean / 方法），供新增 / 编辑任务时做前置校验。
     *
     * @throws IllegalStateException 参数不是 JSON 数组
     */
    public static void validateParamsFormat(String methodParams) {
        if (methodParams == null || methodParams.trim().isEmpty()) {
            return;
        }
        parseParamValues(methodParams);
    }

    private static Object resolveBean(ApplicationContext ctx, String beanName) {
        if (!ctx.containsBean(beanName)) {
            throw new IllegalStateException("Bean不存在[" + beanName + "]");
        }
        return ctx.getBean(beanName);
    }

    private static Object[] parseParamValues(String methodParams) {
        if (methodParams == null || methodParams.trim().isEmpty()) {
            return new Object[0];
        }
        JsonNode node;
        try {
            node = MAPPER.readTree(methodParams);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("方法参数不是合法的JSON[" + methodParams + "]");
        }
        if (node == null || !node.isArray()) {
            throw new IllegalStateException("方法参数必须是JSON数组[" + methodParams + "]");
        }
        List<Object> values = new ArrayList<>(node.size());
        for (JsonNode item : node) {
            values.add(toJavaValue(item));
        }
        return values.toArray();
    }

    private static Object toJavaValue(JsonNode item) {
        if (item == null || item.isNull()) {
            return null;
        }
        if (item.isBoolean()) {
            return item.booleanValue();
        }
        if (item.isInt()) {
            return item.intValue();
        }
        if (item.isLong()) {
            return item.longValue();
        }
        if (item.isNumber()) {
            return item.doubleValue();
        }
        if (item.isTextual()) {
            return item.textValue();
        }
        // 对象 / 嵌套数组：当前不支持，保留原始文本便于排障
        return item.toString();
    }

    private static Method resolveMethod(Class<?> clazz, String beanName, String methodName, Object[] paramValues) {
        Class<?>[] paramTypes = new Class<?>[paramValues.length];
        for (int i = 0; i < paramValues.length; i++) {
            if (paramValues[i] == null) {
                throw new IllegalStateException("方法参数不能包含null[" + beanName + "." + methodName + "]");
            }
            paramTypes[i] = paramValues[i].getClass();
        }
        Method method = findMethod(clazz, methodName, paramTypes);
        if (method == null) {
            throw new IllegalStateException(
                    "方法不存在[" + beanName + "." + methodName + Arrays.toString(paramTypes) + "]");
        }
        adaptParamValues(method.getParameterTypes(), paramValues);
        return method;
    }

    /**
     * 把实参转换为方法声明的参数类型。
     * <p>
     * 只有匹配阶段放宽了数值类型时才需要转换：JSON 整数解析为 Integer，若形参声明为 Long / Double，
     * 直接把 Integer 传给 Method.invoke 会抛 IllegalArgumentException（argument type mismatch）。
     * 基本类型由反射自动拆箱，无需处理。
     */
    private static void adaptParamValues(Class<?>[] declaredTypes, Object[] paramValues) {
        for (int i = 0; i < declaredTypes.length; i++) {
            Class<?> declared = ClassUtils.resolvePrimitiveIfNecessary(declaredTypes[i]);
            Object value = paramValues[i];
            if (value instanceof Integer num) {
                if (declared == Long.class) {
                    paramValues[i] = num.longValue();
                } else if (declared == Double.class) {
                    paramValues[i] = num.doubleValue();
                }
            }
        }
    }

    /**
     * 按方法名和实参类型查找方法。
     * <p><b>注意</b>：不能用 {@code clazz.getMethod(name, paramTypes)} 精确匹配——JSON 解析出的参数
     * 类型是包装类型（Integer/Boolean...），若目标方法参数声明为基本类型（int/boolean...），
     * 精确匹配会直接抛出 NoSuchMethodException。这里改为遍历比较，用
     * {@link ClassUtils#resolvePrimitiveIfNecessary} 把基本类型转换为包装类型后再判断可赋值性，
     * 并对数值类型做 Integer → Long / Double 的宽松匹配，兼容两种参数声明方式。
     */
    private static Method findMethod(Class<?> clazz, String methodName, Class<?>... paramTypes) {
        for (Method method : clazz.getMethods()) {
            if (!method.getName().equals(methodName)) {
                continue;
            }
            Class<?>[] declaredTypes = method.getParameterTypes();
            if (declaredTypes.length != paramTypes.length) {
                continue;
            }
            boolean match = true;
            for (int i = 0; i < declaredTypes.length; i++) {
                if (!isAssignable(ClassUtils.resolvePrimitiveIfNecessary(declaredTypes[i]), paramTypes[i])) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return method;
            }
        }
        return null;
    }

    private static boolean isAssignable(Class<?> declared, Class<?> actual) {
        if (declared.isAssignableFrom(actual)) {
            return true;
        }
        // 数值宽松匹配：JSON 整数默认解析为 Integer，允许匹配声明为 Long / Double 的参数
        if (actual == Integer.class) {
            return declared == Long.class || declared == Double.class;
        }
        return false;
    }
}
