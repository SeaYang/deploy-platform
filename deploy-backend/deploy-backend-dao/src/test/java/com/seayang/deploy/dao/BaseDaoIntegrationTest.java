package com.seayang.deploy.dao;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * DAO 集成测试基类：以 {@link DaoTestApplication} 启动精简上下文
 * （MyBatis-Plus 自动配置 + 分页插件 + Druid + Mapper + Repository），
 * 连接本地 MySQL deploy 库，验证真实 SQL 与逻辑删除行为。
 * <p>
 * 测试数据统一使用 {@link #TEST_PREFIX} 前缀，每条用例结束后按前缀物理清理，不影响库中其他数据。
 */
@SpringBootTest(classes = DaoTestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
public abstract class BaseDaoIntegrationTest {

    /** 测试数据统一前缀，避免与手工数据冲突 */
    protected static final String TEST_PREFIX = "it_";

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    /** 生成带前缀的唯一业务键 */
    protected static String unique(String name) {
        return TEST_PREFIX + name + "_" + (System.nanoTime() % 1_000_000);
    }

    /** 按前缀物理清理各表的测试数据（顺序：凭证 / 关联 → app / cluster） */
    protected void cleanupTestData() {
        jdbcTemplate.update("DELETE FROM kubernetes_cluster_credential WHERE cluster_code LIKE ?", TEST_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM app_kubernetes_cluster WHERE app_name LIKE ? OR cluster_code LIKE ?",
                TEST_PREFIX + "%", TEST_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM app WHERE app_name LIKE ?", TEST_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM cluster WHERE code LIKE ?", TEST_PREFIX + "%");
    }
}
