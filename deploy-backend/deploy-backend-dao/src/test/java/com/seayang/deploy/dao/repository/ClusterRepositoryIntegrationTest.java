package com.seayang.deploy.dao.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seayang.deploy.dao.BaseDaoIntegrationTest;
import com.seayang.deploy.dao.entity.Cluster;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * ClusterRepository 集成测试（真实 MySQL，验证 CRUD 与逻辑删除）
 */
class ClusterRepositoryIntegrationTest extends BaseDaoIntegrationTest {

    @Autowired
    private ClusterRepository clusterRepository;

    private String code;

    @BeforeEach
    void init() {
        cleanupTestData();
        code = unique("k8s-hz-a-prod-01");
    }

    @AfterEach
    void tearDown() {
        cleanupTestData();
    }

    @Test
    void insertAndSelectById() {
        Cluster cluster = new Cluster();
        cluster.setCode(code);
        cluster.setType("kubernetes");
        cluster.setEnv("prod");
        int rows = clusterRepository.insert(cluster);

        assertEquals(1, rows);
        assertNotNull(cluster.getId());

        Cluster loaded = clusterRepository.selectById(cluster.getId());
        assertNotNull(loaded);
        assertEquals(code, loaded.getCode());
        assertEquals("kubernetes", loaded.getType());
        assertEquals("prod", loaded.getEnv());
        assertEquals(0, loaded.getDeleted());
        assertNotNull(loaded.getCreateTime());
    }

    @Test
    void selectByCodeShouldReturnOnlyNotDeleted() {
        Cluster cluster = new Cluster();
        cluster.setCode(code);
        cluster.setType("vm");
        cluster.setEnv("test");
        clusterRepository.insert(cluster);

        assertNotNull(clusterRepository.selectByCode(code));

        jdbcTemplate.update("UPDATE cluster SET deleted = 1 WHERE id = ?", cluster.getId());
        assertNull(clusterRepository.selectByCode(code));
        assertNull(clusterRepository.selectById(cluster.getId()));
    }

    @Test
    void selectByCodeShouldReturnNullWhenNotExist() {
        assertNull(clusterRepository.selectByCode(unique("ghost")));
    }

    @Test
    void pageQueryShouldFilterByTypeAndEnv() {
        String base = unique("cluster");
        insertCluster(base + "-k8s-prod", "kubernetes", "prod");
        insertCluster(base + "-k8s-test", "kubernetes", "test");
        insertCluster(base + "-vm-prod", "vm", "prod");
        insertCluster(base + "-bare-test", "bare_metal", "test");

        IPage<Cluster> k8sProd = clusterRepository.pageQuery(1, 10, new LambdaQueryWrapper<Cluster>()
                .likeRight(Cluster::getCode, base)
                .eq(Cluster::getType, "kubernetes")
                .eq(Cluster::getEnv, "prod"));
        assertEquals(1, k8sProd.getTotal());
        assertTrueEndsWith(k8sProd.getRecords().get(0).getCode(), "-k8s-prod");

        IPage<Cluster> allTest = clusterRepository.pageQuery(1, 10, new LambdaQueryWrapper<Cluster>()
                .likeRight(Cluster::getCode, base)
                .eq(Cluster::getEnv, "test"));
        assertEquals(2, allTest.getTotal());

        IPage<Cluster> all = clusterRepository.pageQuery(1, 2, new LambdaQueryWrapper<Cluster>()
                .likeRight(Cluster::getCode, base)
                .orderByAsc(Cluster::getCode));
        assertEquals(4, all.getTotal());
        assertEquals(2, all.getRecords().size());
        assertEquals(2, all.getPages());
    }

    @Test
    void listByWrapperShouldFilterByType() {
        String base = unique("opt-cluster");
        insertCluster(base + "-k8s", "kubernetes", "prod");
        insertCluster(base + "-vm", "vm", "test");

        List<Cluster> k8s = clusterRepository.listByWrapper(new LambdaQueryWrapper<Cluster>()
                .likeRight(Cluster::getCode, base)
                .eq(Cluster::getType, "kubernetes"));
        assertEquals(1, k8s.size());
        assertTrueEndsWith(k8s.get(0).getCode(), "-k8s");
    }

    private Cluster insertCluster(String c, String type, String env) {
        Cluster cluster = new Cluster();
        cluster.setCode(c);
        cluster.setType(type);
        cluster.setEnv(env);
        clusterRepository.insert(cluster);
        return cluster;
    }

    private static void assertTrueEndsWith(String actual, String suffix) {
        assertNotNull(actual);
        if (!actual.endsWith(suffix)) {
            throw new AssertionError("expected <" + actual + "> to end with <" + suffix + ">");
        }
    }
}
