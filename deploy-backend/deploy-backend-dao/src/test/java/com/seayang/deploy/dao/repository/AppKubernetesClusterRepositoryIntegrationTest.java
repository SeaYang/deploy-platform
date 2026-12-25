package com.seayang.deploy.dao.repository;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seayang.deploy.dao.BaseDaoIntegrationTest;
import com.seayang.deploy.dao.entity.App;
import com.seayang.deploy.dao.entity.AppKubernetesCluster;
import com.seayang.deploy.dao.entity.AppKubernetesClusterDetail;
import com.seayang.deploy.dao.entity.Cluster;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AppKubernetesClusterRepository 集成测试（真实 MySQL）
 * <p>
 * 重点验证：JOIN cluster 派生 env / type（决策 R6：JOIN 的 cluster 需未删除）、
 * 逻辑删除与解绑后重新绑定（决策 R5）、业务键查询与分页。
 */
class AppKubernetesClusterRepositoryIntegrationTest extends BaseDaoIntegrationTest {

    @Autowired
    private AppKubernetesClusterRepository relationRepository;

    @Autowired
    private AppRepository appRepository;

    @Autowired
    private ClusterRepository clusterRepository;

    private String appName;
    private String k8sProdCode;
    private String k8sTestCode;

    @BeforeEach
    void init() {
        cleanupTestData();
        appName = unique("order-service");
        k8sProdCode = unique("k8s-hz-a-prod-01");
        k8sTestCode = unique("k8s-hz-a-test-01");

        App app = new App();
        app.setAppName(appName);
        appRepository.insert(app);
        insertCluster(k8sProdCode, "kubernetes", "prod");
        insertCluster(k8sTestCode, "kubernetes", "test");
    }

    @AfterEach
    void tearDown() {
        cleanupTestData();
    }

    @Test
    void insertAndSelectById() {
        AppKubernetesCluster relation = insertRelation(appName, k8sProdCode, "500m", "512Mi", "2", "2Gi", 3);

        AppKubernetesCluster loaded = relationRepository.selectById(relation.getId());
        assertNotNull(loaded);
        assertEquals(appName, loaded.getAppName());
        assertEquals(k8sProdCode, loaded.getClusterCode());
        assertEquals("500m", loaded.getRequestsCpu());
        assertEquals("512Mi", loaded.getRequestsMemory());
        assertEquals("2", loaded.getLimitsCpu());
        assertEquals("2Gi", loaded.getLimitsMemory());
        assertEquals(3, loaded.getReplicas());
        assertEquals(0, loaded.getDeleted());
        assertNotNull(loaded.getCreateTime());
    }

    @Test
    void selectByAppNameAndClusterCode() {
        insertRelation(appName, k8sProdCode, "500m", "512Mi", "2", "2Gi", 3);

        AppKubernetesCluster found = relationRepository.selectByAppNameAndClusterCode(appName, k8sProdCode);
        assertNotNull(found);
        assertEquals(appName, found.getAppName());

        assertNull(relationRepository.selectByAppNameAndClusterCode(appName, k8sTestCode));
        assertNull(relationRepository.selectByAppNameAndClusterCode(unique("ghost"), k8sProdCode));
    }

    @Test
    void deleteByIdShouldLogicDeleteAndAllowRebind() {
        // 决策 R5：解绑后同一 (app_name, cluster_code) 可重新绑定，历史行保留
        AppKubernetesCluster first = insertRelation(appName, k8sProdCode, "500m", "512Mi", "2", "2Gi", 1);
        int rows = relationRepository.deleteById(first.getId());
        assertEquals(1, rows);

        // 逻辑删除后 MP 查询不可见
        assertNull(relationRepository.selectById(first.getId()));
        assertNull(relationRepository.selectByAppNameAndClusterCode(appName, k8sProdCode));
        // 历史行物理保留且 deleted = 1
        Integer deleted = jdbcTemplate.queryForObject(
                "SELECT deleted FROM app_kubernetes_cluster WHERE id = ?", Integer.class, first.getId());
        assertEquals(1, deleted);

        // 重新绑定
        AppKubernetesCluster second = insertRelation(appName, k8sProdCode, "1", "1Gi", "4", "4Gi", 5);
        assertNotNull(relationRepository.selectByAppNameAndClusterCode(appName, k8sProdCode));
        assertEquals(2, countRowsByBusinessKey(appName, k8sProdCode));
        assertEquals(1, relationRepository.listByAppName(appName).size());

        // 再次删除不可见行，返回 0
        assertEquals(0, relationRepository.deleteById(first.getId()));
    }

    @Test
    void updateByIdShouldOnlyUpdateSpecAndBumpUpdateTime() throws InterruptedException {
        AppKubernetesCluster inserted = insertRelation(appName, k8sProdCode, "500m", "512Mi", "2", "2Gi", 3);
        // 重新读取，拿到 DB 生成的 update_time 作为基线
        AppKubernetesCluster baseline = relationRepository.selectById(inserted.getId());
        assertNotNull(baseline.getUpdateTime());

        // 确保 update_time 有可见变化（DATETIME 精度为秒）
        Thread.sleep(1100);

        AppKubernetesCluster update = new AppKubernetesCluster();
        update.setId(inserted.getId());
        update.setReplicas(6);
        relationRepository.updateById(update);

        AppKubernetesCluster loaded = relationRepository.selectById(inserted.getId());
        assertEquals(6, loaded.getReplicas());
        // 未设置的字段保持原值
        assertEquals("500m", loaded.getRequestsCpu());
        assertEquals("2Gi", loaded.getLimitsMemory());
        assertEquals(appName, loaded.getAppName());
        assertEquals(k8sProdCode, loaded.getClusterCode());
        // ON UPDATE CURRENT_TIMESTAMP 生效
        assertTrue(loaded.getUpdateTime().after(baseline.getUpdateTime()),
                "update_time 应被刷新: before=" + baseline.getUpdateTime() + ", after=" + loaded.getUpdateTime());
    }

    @Test
    void detailQueriesShouldJoinClusterAndDeriveEnvAndType() {
        AppKubernetesCluster prodRelation = insertRelation(appName, k8sProdCode, "500m", "512Mi", "2", "2Gi", 3);
        AppKubernetesCluster testRelation = insertRelation(appName, k8sTestCode, "250m", "256Mi", "1", "1Gi", 1);

        // 详情：附带集群 env / type
        AppKubernetesClusterDetail detail = relationRepository.selectDetailById(prodRelation.getId());
        assertNotNull(detail);
        assertEquals("prod", detail.getClusterEnv());
        assertEquals("kubernetes", detail.getClusterType());

        // 正向：某应用部署在哪些集群
        List<AppKubernetesClusterDetail> byApp = relationRepository.listDetail(appName, null, null);
        assertEquals(2, byApp.size());
        assertEquals(2, byApp.stream().map(AppKubernetesClusterDetail::getClusterEnv).distinct().count());

        // 反向：某集群上有哪些应用
        List<AppKubernetesClusterDetail> byCluster = relationRepository.listDetail(null, k8sTestCode, null);
        assertEquals(1, byCluster.size());
        assertEquals(testRelation.getId(), byCluster.get(0).getId());
        assertEquals("test", byCluster.get(0).getClusterEnv());

        // 按环境过滤：查"某应用在生产环境的集群"
        List<AppKubernetesClusterDetail> prodOnly = relationRepository.listDetail(appName, null, "prod");
        assertEquals(1, prodOnly.size());
        assertEquals(k8sProdCode, prodOnly.get(0).getClusterCode());
    }

    @Test
    void detailQueriesShouldExcludeRelationsOfLogicallyDeletedCluster() {
        // 决策 R6：JOIN 的 cluster 已逻辑删除时，关联不对外展示
        AppKubernetesCluster relation = insertRelation(appName, k8sTestCode, "250m", "256Mi", "1", "1Gi", 1);
        insertRelation(appName, k8sProdCode, "500m", "512Mi", "2", "2Gi", 3);

        Cluster testCluster = clusterRepository.selectByCode(k8sTestCode);
        jdbcTemplate.update("UPDATE cluster SET deleted = 1 WHERE id = ?", testCluster.getId());

        // 详情查不到
        assertNull(relationRepository.selectDetailById(relation.getId()));
        // 列表只剩 prod 那条
        List<AppKubernetesClusterDetail> byApp = relationRepository.listDetail(appName, null, null);
        assertEquals(1, byApp.size());
        assertEquals(k8sProdCode, byApp.get(0).getClusterCode());
        // 反向按已删集群编码查，也为空
        assertEquals(0, relationRepository.listDetail(null, k8sTestCode, null).size());
        // 关联行本身仍为未删除（只是悬空引用）
        assertNotNull(relationRepository.selectById(relation.getId()));
    }

    @Test
    void detailPageShouldPaginateAndFilterByEnv() {
        // 再加两个 K8s 集群，构造 3 条关联（2 prod + 1 test）
        String anotherProd = unique("k8s-sh-a-prod-01");
        insertCluster(anotherProd, "kubernetes", "prod");
        insertRelation(appName, k8sProdCode, "500m", "512Mi", "2", "2Gi", 3);
        insertRelation(appName, k8sTestCode, "250m", "256Mi", "1", "1Gi", 1);
        insertRelation(appName, anotherProd, "1", "1Gi", "2", "2Gi", 2);

        IPage<AppKubernetesClusterDetail> all = relationRepository.pageDetail(1, 2, appName, null, null);
        assertEquals(3, all.getTotal());
        assertEquals(2, all.getRecords().size());
        assertEquals(2, all.getPages());
        // ORDER BY r.id DESC：第一条应是最后插入的 anotherProd
        assertEquals(anotherProd, all.getRecords().get(0).getClusterCode());

        IPage<AppKubernetesClusterDetail> prodPage = relationRepository.pageDetail(1, 10, appName, null, "prod");
        assertEquals(2, prodPage.getTotal());
        assertEquals(2, prodPage.getRecords().stream()
                .filter(d -> "prod".equals(d.getClusterEnv())).count());

        IPage<AppKubernetesClusterDetail> byCluster = relationRepository.pageDetail(1, 10, null, k8sTestCode, null);
        assertEquals(1, byCluster.getTotal());
    }

    @Test
    void countMethodsShouldCountOnlyNotDeleted() {
        AppKubernetesCluster r1 = insertRelation(appName, k8sProdCode, "500m", "512Mi", "2", "2Gi", 3);
        insertRelation(appName, k8sTestCode, "250m", "256Mi", "1", "1Gi", 1);

        assertEquals(2, relationRepository.countByAppName(appName));
        assertEquals(1, relationRepository.countByClusterCode(k8sProdCode));

        relationRepository.deleteById(r1.getId());
        assertEquals(1, relationRepository.countByAppName(appName));
        assertEquals(0, relationRepository.countByClusterCode(k8sProdCode));
    }

    // ===== helpers =====

    private Cluster insertCluster(String code, String type, String env) {
        Cluster cluster = new Cluster();
        cluster.setCode(code);
        cluster.setType(type);
        cluster.setEnv(env);
        clusterRepository.insert(cluster);
        return cluster;
    }

    private AppKubernetesCluster insertRelation(String app, String clusterCode, String reqCpu, String reqMem,
                                                String limCpu, String limMem, int replicas) {
        AppKubernetesCluster relation = new AppKubernetesCluster();
        relation.setAppName(app);
        relation.setClusterCode(clusterCode);
        relation.setRequestsCpu(reqCpu);
        relation.setRequestsMemory(reqMem);
        relation.setLimitsCpu(limCpu);
        relation.setLimitsMemory(limMem);
        relation.setReplicas(replicas);
        relationRepository.insert(relation);
        return relation;
    }

    private int countRowsByBusinessKey(String app, String clusterCode) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM app_kubernetes_cluster WHERE app_name = ? AND cluster_code = ?",
                Integer.class, app, clusterCode);
        return count == null ? 0 : count;
    }
}
