package com.seayang.deploy.dao.repository;

import com.seayang.deploy.dao.BaseDaoIntegrationTest;
import com.seayang.deploy.dao.entity.Cluster;
import com.seayang.deploy.dao.entity.KubernetesClusterCredential;
import com.seayang.deploy.dao.entity.KubernetesClusterCredentialDetail;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * KubernetesClusterCredentialRepository 集成测试（真实 MySQL）
 * <p>
 * 重点验证：按编码查询 / 更新、uk_cluster_code 重复插入抛 DuplicateKeyException、
 * LEFT JOIN 列表包含未配置的 K8s 集群且排除 vm 集群、token 在 SQL 层脱敏。
 */
class KubernetesClusterCredentialRepositoryIntegrationTest extends BaseDaoIntegrationTest {

    @Autowired
    private KubernetesClusterCredentialRepository credentialRepository;

    @Autowired
    private ClusterRepository clusterRepository;

    private String configuredCode;
    private String unconfiguredCode;
    private String vmCode;

    @BeforeEach
    void init() {
        cleanupTestData();
        configuredCode = unique("k8s-hz-a-prod-01");
        unconfiguredCode = unique("k8s-sh-a-prod-01");
        vmCode = unique("vm-hz-a-test-01");
        insertCluster(configuredCode, "kubernetes", "prod");
        insertCluster(unconfiguredCode, "kubernetes", "prod");
        insertCluster(vmCode, "vm", "test");
    }

    @AfterEach
    void tearDown() {
        cleanupTestData();
    }

    @Test
    void insertSelectAndUpdate() {
        KubernetesClusterCredential entity = credential(configuredCode, "https://10.0.0.1:6443", "token-abcdef1234");
        credentialRepository.insert(entity);
        assertNotNull(entity.getId());

        KubernetesClusterCredential loaded = credentialRepository.selectByClusterCode(configuredCode);
        assertNotNull(loaded);
        assertEquals("https://10.0.0.1:6443", loaded.getApiServerUrl());
        assertEquals("token-abcdef1234", loaded.getToken());
        assertEquals(1, loaded.getVerifySsl());
        assertEquals(0, loaded.getDeleted());
        assertNull(loaded.getServerVersion());

        KubernetesClusterCredential update = new KubernetesClusterCredential();
        update.setId(loaded.getId());
        update.setApiServerUrl("https://10.0.0.9:6443");
        update.setServerVersion("v1.23.3");
        credentialRepository.updateById(update);

        KubernetesClusterCredential reloaded = credentialRepository.selectByClusterCode(configuredCode);
        assertEquals("https://10.0.0.9:6443", reloaded.getApiServerUrl());
        assertEquals("v1.23.3", reloaded.getServerVersion());
        // 未设置的字段保持原值
        assertEquals("token-abcdef1234", reloaded.getToken());
        assertEquals(1, reloaded.getVerifySsl());
    }

    @Test
    void duplicateClusterCodeShouldThrowDuplicateKey() {
        credentialRepository.insert(credential(configuredCode, "https://a:6443", "t1"));
        KubernetesClusterCredential dup = credential(configuredCode, "https://b:6443", "t2");
        assertThrows(DuplicateKeyException.class, () -> credentialRepository.insert(dup));
    }

    @Test
    void listDetailShouldIncludeUnconfiguredK8sAndExcludeVmAndMaskToken() {
        credentialRepository.insert(credential(configuredCode, "https://10.0.0.1:6443", "token-abcdef1234"));

        List<KubernetesClusterCredentialDetail> all = credentialRepository.listDetail();
        List<KubernetesClusterCredentialDetail> mine = all.stream()
                .filter(d -> d.getClusterCode().startsWith(TEST_PREFIX))
                .toList();

        // 两个 K8s 集群都在（含未配置的），vm 集群不出现
        assertEquals(2, mine.size());
        assertFalse(mine.stream().anyMatch(d -> d.getClusterCode().equals(vmCode)));

        KubernetesClusterCredentialDetail configured = mine.stream()
                .filter(d -> d.getClusterCode().equals(configuredCode)).findFirst().orElseThrow();
        assertTrue(configured.getConfigured());
        assertTrue(configured.getTokenConfigured());
        assertEquals("https://10.0.0.1:6443", configured.getApiServerUrl());
        assertEquals("prod", configured.getClusterEnv());
        // token 在 SQL 层脱敏：**** + 末 4 位
        assertEquals("****1234", configured.getTokenMasked());
        assertEquals(Boolean.TRUE, configured.getVerifySsl());

        KubernetesClusterCredentialDetail unconfigured = mine.stream()
                .filter(d -> d.getClusterCode().equals(unconfiguredCode)).findFirst().orElseThrow();
        assertFalse(unconfigured.getConfigured());
        assertFalse(unconfigured.getTokenConfigured());
        assertNull(unconfigured.getApiServerUrl());
        assertNull(unconfigured.getTokenMasked());
        assertNull(unconfigured.getId());
    }

    @Test
    void selectDetailByClusterCodeShouldReturnUnconfiguredOrNull() {
        KubernetesClusterCredentialDetail unconfigured = credentialRepository.selectDetailByClusterCode(unconfiguredCode);
        assertNotNull(unconfigured);
        assertFalse(unconfigured.getConfigured());
        assertEquals("prod", unconfigured.getClusterEnv());

        // vm 集群不是 K8s：不返回
        assertNull(credentialRepository.selectDetailByClusterCode(vmCode));
        // 不存在的集群
        assertNull(credentialRepository.selectDetailByClusterCode(unique("ghost")));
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

    private KubernetesClusterCredential credential(String code, String url, String token) {
        KubernetesClusterCredential c = new KubernetesClusterCredential();
        c.setClusterCode(code);
        c.setApiServerUrl(url);
        c.setToken(token);
        c.setVerifySsl(1);
        return c;
    }
}
