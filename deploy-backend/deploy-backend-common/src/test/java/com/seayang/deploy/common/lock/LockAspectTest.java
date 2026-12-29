package com.seayang.deploy.common.lock;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.Pointcut;
import org.springframework.core.Ordered;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link LockAspect} 的不依赖 Redis 的测试：Mock {@link DistributedLockService} 记录调用，验证
 * SpEL key 解析、wait/lease 换算、业务异常（含受检异常）原样传播，以及与事务切面的顺序（C12）。
 *
 * <p>顺序验证方式：Mock 的锁服务与一个记录事件的 {@link PlatformTransactionManager} 共同写入同一个事件列表，
 * 断言事件序列为 加锁 → 开事务 → 业务 → 提交 → 解锁。</p>
 */
class LockAspectTest {

    /** 记录锁服务与事务管理器的调用顺序 */
    private static final List<String> EVENTS = new ArrayList<>();

    /** Mock 锁服务：按 Aspect 的调用方式记录事件，并支持"锁被占"场景 */
    private DistributedLockService lockService;

    @BeforeEach
    void reset() {
        EVENTS.clear();
        lockService = new RecordingLockService(EVENTS, false);
    }

    @AfterEach
    void clear() {
        EVENTS.clear();
    }

    // ------------------------------------------------------------------ 目标类

    public static class Target {

        @DistributedLock(key = "app:#{#appName}", description = "更新应用")
        public String plain(String appName) {
            EVENTS.add("business:" + appName);
            return "ok:" + appName;
        }

        @DistributedLock(key = "app:#{#appName}", waitTime = 5, leaseTime = 60)
        public String withWaitAndLease(String appName) {
            EVENTS.add("business");
            return "ok";
        }

        @DistributedLock(key = "'const:' + #id")
        public String constantPlusArg(Long id) {
            EVENTS.add("business");
            return "ok";
        }

        /** 纯表达式（无 #{} 占位符）：整条 key 作为 SpEL 求值 */
        @DistributedLock(key = "#appName")
        public String pureExpression(String appName) {
            EVENTS.add("business");
            return "ok";
        }

        /** 模板 + 多参数拼接 */
        @DistributedLock(key = "deploy:#{#appName}:#{#env}")
        public String templateWithTwoParams(String appName, String env) {
            EVENTS.add("business");
            return "ok";
        }

        @DistributedLock(key = "app:#{#appName")
        public String badSpel(String appName) {
            EVENTS.add("business");
            return "ok";
        }

        /** 模板里引用了不存在的变量：求值为空，切面必须拒绝（否则拼成 "app:" 让不同业务落到同一把锁） */
        @DistributedLock(key = "app:#{#missing}")
        public String unknownVariable(String appName) {
            EVENTS.add("business");
            return "ok";
        }

        /** 纯表达式求值为 null（如传了 null 参数）同样拒绝 */
        @DistributedLock(key = "#appName")
        public String pureExpressionNull(String appName) {
            EVENTS.add("business");
            return "ok";
        }

        @DistributedLock(key = "app:#{#appName}")
        public String throwsRuntime(String appName) {
            EVENTS.add("business");
            throw new IllegalStateException("boom");
        }

        @DistributedLock(key = "app:#{#appName}")
        public String throwsChecked(String appName) throws Exception {
            EVENTS.add("business");
            throw new Exception("checked-boom");
        }

        @DistributedLock(key = "app:#{#appName}")
        @Transactional
        public String withTx(String appName) {
            EVENTS.add("business:txActive=" + TransactionSynchronizationManager.isActualTransactionActive());
            return "ok";
        }
    }

    /** 记录 begin / commit / rollback 的事务管理器，不连任何数据库 */
    private static class RecordingTransactionManager implements PlatformTransactionManager {

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) throws TransactionException {
            boolean actual = definition != null && definition.getPropagationBehavior() != TransactionDefinition.PROPAGATION_NEVER
                    && definition.getPropagationBehavior() != TransactionDefinition.PROPAGATION_NOT_SUPPORTED;
            if (actual) {
                TransactionSynchronizationManager.setActualTransactionActive(true);
                EVENTS.add("tx:begin");
            }
            // Spring 7 的构造器：(name, transaction, newTransaction, newSynchronization, readOnly, debug, activated, suspendedResources)
            return new DefaultTransactionStatus("tx", new Object(), actual, actual, false, true, actual, null);
        }

        @Override
        public void commit(TransactionStatus status) throws TransactionException {
            EVENTS.add("tx:commit");
            TransactionSynchronizationManager.clear();
        }

        @Override
        public void rollback(TransactionStatus status) throws TransactionException {
            EVENTS.add("tx:rollback");
            TransactionSynchronizationManager.clear();
        }
    }

    /** 记录事件的 Mock 锁服务 */
    private static class RecordingLockService implements DistributedLockService {

        private final List<String> events;

        private final boolean alwaysFail;

        RecordingLockService(List<String> events, boolean alwaysFail) {
            this.events = events;
            this.alwaysFail = alwaysFail;
        }

        @Override
        public boolean tryLock(String key) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean tryLock(String key, Duration waitTime) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean tryLock(String key, Duration waitTime, Duration leaseTime) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void unlock(String key) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isHeldByCurrentThread(String key) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> T executeWithLock(String key, Duration waitTime, Duration leaseTime,
                                     Supplier<T> action) {
            events.add("lock:acquire:" + key + ":" + waitTime.toMillis() + ":" + (leaseTime == null ? "watchdog" : leaseTime.toMillis()));
            if (alwaysFail) {
                throw new LockAcquisitionException("操作正在进行中，请稍后再试, key=" + key);
            }
            try {
                return action.get();
            } finally {
                events.add("lock:release:" + key);
            }
        }

        @Override
        public <T> T executeWithLock(String key, Supplier<T> action) {
            return executeWithLock(key, Duration.ZERO, null, action);
        }

        @Override
        public <T> T executeWithLock(String key, Duration waitTime, Supplier<T> action) {
            return executeWithLock(key, waitTime, null, action);
        }

        @Override
        public void executeWithLockVoid(String key, Runnable action) {
            executeWithLockVoid(key, Duration.ZERO, null, action);
        }

        @Override
        public void executeWithLockVoid(String key, Duration waitTime, Runnable action) {
            executeWithLockVoid(key, waitTime, null, action);
        }

        @Override
        public void executeWithLockVoid(String key, Duration waitTime, Duration leaseTime, Runnable action) {
            events.add("lock:acquire:" + key + ":" + waitTime.toMillis() + ":" + (leaseTime == null ? "watchdog" : leaseTime.toMillis()));
            if (alwaysFail) {
                throw new LockAcquisitionException("操作正在进行中，请稍后再试, key=" + key);
            }
            try {
                action.run();
            } finally {
                events.add("lock:release:" + key);
            }
        }
    }

    // ------------------------------------------------------------------ 代理构建

    private Target proxyWith(PlatformTransactionManager txManager) {
        AspectJProxyFactory factory = new AspectJProxyFactory(new Target());
        factory.addAspect(new LockAspect(lockService));
        if (txManager != null) {
            // 事务拦截器走 Spring 的 AnnotationTransactionAttributeSource + TransactionInterceptor，
            // order 与生产一致：TransactionInterceptor 默认 LOWEST_PRECEDENCE，LockAspect 的 order 更小即更靠外层
            TransactionInterceptor tx = new TransactionInterceptor();
            tx.setTransactionManager(txManager);
            tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
            DefaultPointcutAdvisor txAdvisor = new DefaultPointcutAdvisor(Pointcut.TRUE, tx);
            txAdvisor.setOrder(Ordered.LOWEST_PRECEDENCE);
            factory.addAdvisors(txAdvisor);
        }
        return factory.getProxy();
    }

    // ------------------------------------------------------------------ 用例

    @Test
    void spelKeyShouldResolveMethodParameter() {
        Target target = proxyWith(null);

        assertEquals("ok:order-service", target.plain("order-service"));
        assertEquals(List.of("lock:acquire:app:order-service:0:watchdog", "business:order-service", "lock:release:app:order-service"), EVENTS);
    }

    @Test
    void spelKeyShouldSupportConstantConcatenation() {
        Target target = proxyWith(null);

        target.constantPlusArg(42L);

        assertEquals("lock:acquire:const:42:0:watchdog", EVENTS.get(0));
    }

    @Test
    void pureExpressionKeyShouldBeEvaluatedAsWholeExpression() {
        Target target = proxyWith(null);

        target.pureExpression("order-service");

        assertEquals("lock:acquire:order-service:0:watchdog", EVENTS.get(0));
    }

    @Test
    void templateKeyShouldConcatenateLiteralsAndMultipleExpressions() {
        Target target = proxyWith(null);

        target.templateWithTwoParams("order-service", "prod");

        assertEquals("lock:acquire:deploy:order-service:prod:0:watchdog", EVENTS.get(0));
    }

    @Test
    void waitAndLeaseShouldBeConvertedToDuration() {
        Target target = proxyWith(null);

        target.withWaitAndLease("order-service");

        assertEquals("lock:acquire:app:order-service:5000:60000", EVENTS.get(0));
    }

    @Test
    void malformedSpelShouldThrowIllegalStateAndNotRunBusiness() {
        Target target = proxyWith(null);

        // "app:#{#appName" 缺少 "}"，属于未闭合模板，应在求值阶段给出可定位的错误
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> target.badSpel("order-service"));

        assertTrue(ex.getMessage().contains("未闭合"), "应给出可定位的错误: " + ex.getMessage());
        assertFalse(EVENTS.contains("business"), "SpEL 解析失败不应执行业务");
        assertTrue(EVENTS.isEmpty(), "key 非法不应尝试加锁: " + EVENTS);
    }

    @Test
    void unknownVariableInTemplateShouldBeRejectedInsteadOfProducingTruncatedKey() {
        // TemplateParserContext 会把 null 渲染为空串，"app:#{#missing}" 若不校验会拼成 "app:"——
        // 不同业务落到同一把锁。切面必须在求值阶段拒绝，并且不执行业务
        Target target = proxyWith(null);

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> target.unknownVariable("order-service"));

        assertTrue(ex.getMessage().contains("#missing"), "错误信息应指出是哪个表达式: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("app:#{#missing}"), "错误信息应包含原始 key: " + ex.getMessage());
        assertFalse(EVENTS.contains("business"), "key 非法不应执行业务");
        assertTrue(EVENTS.isEmpty(), "key 非法不应尝试加锁: " + EVENTS);
    }

    @Test
    void pureExpressionEvaluatingToNullShouldBeRejected() {
        Target target = proxyWith(null);

        assertThrows(IllegalStateException.class, () -> target.pureExpressionNull(null));

        assertFalse(EVENTS.contains("business"), "key 非法不应执行业务");
        assertTrue(EVENTS.isEmpty(), "key 非法不应尝试加锁: " + EVENTS);
    }

    @Test
    void runtimeExceptionShouldPropagateAndReleaseLock() {
        Target target = proxyWith(null);

        assertThrows(IllegalStateException.class, () -> target.throwsRuntime("order-service"));

        assertEquals("lock:release:app:order-service", EVENTS.get(EVENTS.size() - 1));
    }

    @Test
    void checkedExceptionShouldPropagateAsOriginalTypeAndReleaseLock() {
        Target target = proxyWith(null);

        Exception ex = assertThrows(Exception.class, () -> target.throwsChecked("order-service"));

        assertEquals("checked-boom", ex.getMessage());
        assertEquals("lock:release:app:order-service", EVENTS.get(EVENTS.size() - 1));
    }

    @Test
    void lockNotAcquiredShouldSkipBusinessAndTx() {
        lockService = new RecordingLockService(EVENTS, true);
        Target target = proxyWith(new RecordingTransactionManager());

        LockAcquisitionException ex = assertThrows(LockAcquisitionException.class, () -> target.withTx("order-service"));

        assertTrue(ex.getMessage().contains("order-service"));
        assertFalse(EVENTS.contains("tx:begin"), "拿不到锁不应开事务");
        assertFalse(EVENTS.stream().anyMatch(e -> e.startsWith("business")));
    }

    @Test
    void lockShouldWrapTransactionAcquireBeforeBeginAndReleaseAfterCommit() {
        Target target = proxyWith(new RecordingTransactionManager());

        target.withTx("order-service");

        assertEquals(List.of(
                "lock:acquire:app:order-service:0:watchdog",
                "tx:begin",
                "business:txActive=true",
                "tx:commit",
                "lock:release:app:order-service"
        ), EVENTS, "顺序应为 加锁 → 开事务 → 业务 → 提交 → 解锁");
    }

    @Test
    void lockAspectOrderShouldBeOutermostComparedToTransactionInterceptor() {
        // C12：LockAspect 的 order 必须严格小于事务切面（LOWEST_PRECEDENCE）
        assertTrue(LockAspect.ORDER < Ordered.LOWEST_PRECEDENCE);
        assertTrue(LockAspect.ORDER > 0, "order 应为正数，避免与框架内部最高优先级切面冲突");
    }
}
