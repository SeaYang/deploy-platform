package com.seayang.deploy.common.lock;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.ParserContext;
import org.springframework.expression.common.TemplateParserContext;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.util.StringUtils;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * {@link DistributedLock} 切面：解析 SpEL key → 调 {@link DistributedLockService#executeWithLock} 包裹目标方法。
 *
 * <p>顺序（设计文档 C12）：{@code @Order} 必须小于事务切面。{@code TransactionInterceptor} 默认为
 * {@code Ordered.LOWEST_PRECEDENCE}，自定义 {@code @Aspect} 不加 {@code @Order} 时也是 {@code LOWEST_PRECEDENCE}，
 * 同级时 advisor 顺序取决于 bean 注册顺序、不确定；一旦事务切面在外层，就会出现"事务已开但还没拿锁"、
 * "解锁后事务还没提交"。这里取 {@code LOWEST_PRECEDENCE - 100}，比事务更靠外层，且留出余量给更外层的切面。</p>
 *
 * <p>SpEL 通过 {@link MethodBasedEvaluationContext} 求值，{@code #appName} 依赖参数名，而参数名依赖编译期
 * {@code -parameters}（由 {@code spring-boot-starter-parent} 默认开启）。SpEL 在运行时求值、启动期不校验，
 * 解析失败在第一次调用时才暴露，这里捕获后抛 {@link IllegalStateException}，不会静默放行。</p>
 */
@Slf4j
@Aspect
@Order(LockAspect.ORDER)
public class LockAspect {

    /** 比事务切面（LOWEST_PRECEDENCE）更靠外层，保证锁范围覆盖整个事务 */
    public static final int ORDER = Ordered.LOWEST_PRECEDENCE - 100;

    private static final ExpressionParser PARSER = new SpelExpressionParser();

    /**
     * 模板上下文：key 支持 {@code "app:#{#appName}"} 这种"字面量 + #{表达式}"写法（与 Spring Cache 的 key 风格一致）。
     * 整条 key 都是纯表达式（如 {@code "#appName"}）时则直接按表达式求值。
     */
    private static final ParserContext TEMPLATE_CONTEXT = new TemplateParserContext("#{", "}");

    /** 模板占位符前缀 / 后缀，用于判断 key 是否为"字面量 + #{表达式}"写法 */
    private static final String TEMPLATE_PREFIX = "#{";

    private static final String TEMPLATE_SUFFIX = "}";

    private final DistributedLockService lockService;

    public LockAspect(DistributedLockService lockService) {
        this.lockService = Objects.requireNonNull(lockService, "lockService");
    }

    @Around("@annotation(distributedLock)")
    public Object around(ProceedingJoinPoint pjp, DistributedLock distributedLock) throws Throwable {
        Method method = ((MethodSignature) pjp.getSignature()).getMethod();
        String key = resolveKey(distributedLock.key(), method, pjp.getArgs());
        Duration waitTime = Duration.ofMillis(distributedLock.timeUnit().toMillis(distributedLock.waitTime()));
        Duration leaseTime = distributedLock.leaseTime() < 0 ? null
                : Duration.ofMillis(distributedLock.timeUnit().toMillis(distributedLock.leaseTime()));
        String description = distributedLock.description();
        String target = pjp.getSignature().toShortString();

        try {
            return lockService.executeWithLock(key, waitTime, leaseTime, () -> {
                log.debug("分布式锁内执行, key={}, description={}, target={}", key, description, target);
                try {
                    return pjp.proceed();
                } catch (RuntimeException | Error e) {
                    throw e;
                } catch (Throwable e) {
                    // Supplier 不允许抛受检异常，先包一层，执行后在下方原样解包
                    throw new AspectThrowableWrapper(e);
                }
            });
        } catch (AspectThrowableWrapper wrapper) {
            throw wrapper.target;
        }
    }

    /** SpEL 求值；解析失败或任一片段求值为空时抛 IllegalStateException，不静默放行 */
    private String resolveKey(String rawKey, Method method, Object[] args) {
        if (!StringUtils.hasText(rawKey)) {
            throw new IllegalStateException("@DistributedLock.key 不能为空, method=" + method.toGenericString());
        }
        String trimmed = rawKey.trim();
        try {
            MethodBasedEvaluationContext context = new MethodBasedEvaluationContext(null, method, args, new DefaultParameterNameDiscoverer());
            String key;
            if (trimmed.contains(TEMPLATE_PREFIX)) {
                // 模板写法：先逐个校验每个 #{expr} 片段都解析到非空值，再整体求值。
                // 否则 TemplateParserContext 会把 null 渲染为空串，"app:#{#name}" 拼成 "app:" 这种残缺 key，
                // 让不同业务落到同一把锁——必须拒绝而不是静默继续
                for (String expr : templateExpressions(trimmed)) {
                    Object value = PARSER.parseExpression(expr).getValue(context);
                    if (value == null || !StringUtils.hasText(String.valueOf(value))) {
                        throw new IllegalStateException("@DistributedLock.key 模板表达式求值为空, expression=" + expr
                                + ", rawKey=" + rawKey + "（请检查变量名是否与方法参数一致）");
                    }
                }
                key = PARSER.parseExpression(trimmed, TEMPLATE_CONTEXT).getValue(context, String.class);
            } else {
                Object value = PARSER.parseExpression(trimmed).getValue(context);
                if (value == null || !StringUtils.hasText(String.valueOf(value))) {
                    throw new IllegalStateException("@DistributedLock.key 表达式求值为空, rawKey=" + rawKey);
                }
                key = String.valueOf(value);
            }
            if (!StringUtils.hasText(key)) {
                throw new IllegalStateException("@DistributedLock.key 解析结果为空, rawKey=" + rawKey);
            }
            return key;
        } catch (IllegalStateException e) {
            log.error("分布式锁 key 解析失败, rawKey={}, method={}", rawKey, method.toGenericString(), e);
            throw e;
        } catch (RuntimeException e) {
            log.error("分布式锁 key 解析失败, rawKey={}, method={}", rawKey, method.toGenericString(), e);
            throw new IllegalStateException("分布式锁 key 解析失败, rawKey=" + rawKey, e);
        }
    }

    /** 提取模板中所有 {@code #{expr}} 片段的表达式文本（不含定界符） */
    private static List<String> templateExpressions(String template) {
        List<String> expressions = new ArrayList<>();
        int from = 0;
        while (true) {
            int start = template.indexOf(TEMPLATE_PREFIX, from);
            if (start < 0) {
                break;
            }
            int end = template.indexOf(TEMPLATE_SUFFIX, start + TEMPLATE_PREFIX.length());
            if (end < 0) {
                // 没有闭合的 #}：交给 SpEL 解析器报语法错误
                throw new IllegalStateException("@DistributedLock.key 模板表达式未闭合, rawKey=" + template);
            }
            expressions.add(template.substring(start + TEMPLATE_PREFIX.length(), end));
            from = end + TEMPLATE_SUFFIX.length();
        }
        return expressions;
    }

    /**
     * {@code Supplier} 不允许抛受检异常，而 {@code pjp.proceed()} 声明 {@code throws Throwable}。
     * 目标方法抛出受检异常时先包一层，执行完后再在 {@link #around} 中原样解包抛出。
     */
    private static final class AspectThrowableWrapper extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final Throwable target;

        private AspectThrowableWrapper(Throwable target) {
            super(null, target, false, false);
            this.target = target;
        }
    }
}
