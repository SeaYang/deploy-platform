package com.seayang.deploy.service.service.impl;

import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.dao.entity.Cluster;
import com.seayang.deploy.dao.entity.KubernetesClusterCredential;
import com.seayang.deploy.dao.entity.KubernetesClusterCredentialDetail;
import com.seayang.deploy.dao.repository.ClusterRepository;
import com.seayang.deploy.dao.repository.KubernetesClusterCredentialRepository;
import com.seayang.deploy.facade.request.KubernetesClusterCredentialSaveRequest;
import com.seayang.deploy.facade.request.KubernetesClusterCredentialTestRequest;
import com.seayang.deploy.facade.response.KubernetesConnectionTestResponse;
import com.seayang.deploy.facade.response.KubernetesClusterCredentialResponse;
import com.seayang.deploy.service.k8s.KubernetesConnectionTester;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * K8s 集群访问凭证服务单元测试（Mock Repository / Tester / TransactionTemplate）
 * <p>
 * 覆盖设计文档 8.1 "Service" 行：探测失败不落库、探测成功落库并写版本 / 时间、修改 token 为空用旧值、
 * 非 K8s 集群拒绝、地址格式校验、Bearer 前缀剥离、末尾 / 去掉、测试接口不写库。
 */
@ExtendWith(MockitoExtension.class)
class KubernetesClusterCredentialServiceImplTest {

    private static final String K8S = "k8s-hz-a-prod-01";
    private static final String VM = "vm-hz-a-test-01";
    private static final String OLD_TOKEN = "old-token-value";

    @Mock
    private KubernetesClusterCredentialRepository credentialRepository;

    @Mock
    private ClusterRepository clusterRepository;

    @Mock
    private KubernetesConnectionTester connectionTester;

    private KubernetesClusterCredentialServiceImpl service;

    private Cluster k8sCluster;
    private Cluster vmCluster;

    @BeforeEach
    void setUp() {
        service = new KubernetesClusterCredentialServiceImpl();
        ReflectionTestUtils.setField(service, "credentialRepository", credentialRepository);
        ReflectionTestUtils.setField(service, "clusterRepository", clusterRepository);
        ReflectionTestUtils.setField(service, "connectionTester", connectionTester);
        // TransactionOperations 直接执行回调，不真正开事务（单元测试无数据源）
        TransactionOperations noop = new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(null);
            }
        };
        ReflectionTestUtils.setField(service, "transactionOps", noop);

        k8sCluster = new Cluster();
        k8sCluster.setCode(K8S);
        k8sCluster.setType("kubernetes");
        k8sCluster.setEnv("prod");
        vmCluster = new Cluster();
        vmCluster.setCode(VM);
        vmCluster.setType("vm");
        vmCluster.setEnv("test");
    }

    private KubernetesClusterCredentialSaveRequest saveRequest(String url, String token) {
        KubernetesClusterCredentialSaveRequest r = new KubernetesClusterCredentialSaveRequest();
        r.setClusterCode(K8S);
        r.setApiServerUrl(url);
        r.setToken(token);
        r.setVerifySsl(false);
        return r;
    }

    private KubernetesClusterCredential existing(String url, String token) {
        KubernetesClusterCredential c = new KubernetesClusterCredential();
        c.setId(7L);
        c.setClusterCode(K8S);
        c.setApiServerUrl(url);
        c.setToken(token);
        c.setVerifySsl(1);
        return c;
    }

    private KubernetesClusterCredentialDetail detail(boolean configured) {
        return detail(configured, "https://a:6443");
    }

    private KubernetesClusterCredentialDetail detail(boolean configured, String url) {
        KubernetesClusterCredentialDetail d = new KubernetesClusterCredentialDetail();
        d.setClusterCode(K8S);
        d.setClusterEnv("prod");
        d.setConfigured(configured);
        d.setApiServerUrl(configured ? url : null);
        d.setTokenMasked(configured ? "****ken1" : null);
        d.setTokenConfigured(configured);
        d.setVerifySsl(configured ? Boolean.FALSE : null);
        d.setServerVersion(configured ? "v1.23.3" : null);
        return d;
    }

    private KubernetesConnectionTestResponse ok() {
        return KubernetesConnectionTestResponse.ok("v1.23.3", 120L);
    }

    private KubernetesConnectionTestResponse forbidden() {
        return KubernetesConnectionTestResponse.fail("FORBIDDEN", "缺少 pods 权限", "v1.23.3", 80L);
    }

    // ===== 新增 =====

    @Test
    void saveShouldInsertWhenProbeSucceedsAndNoExisting() {
        when(clusterRepository.selectByCode(K8S)).thenReturn(k8sCluster);
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(null);
        when(connectionTester.test(eq("https://192.168.10.130:6443"), eq("new-token"), eq(false)))
                .thenReturn(ok());
        when(credentialRepository.selectDetailByClusterCode(K8S))
                .thenReturn(detail(true, "https://192.168.10.130:6443"));

        KubernetesClusterCredentialResponse res = service.save(saveRequest(
                " https://192.168.10.130:6443/ ", "  new-token  "));

        assertTrue(res.getConfigured());
        assertEquals("https://192.168.10.130:6443", res.getApiServerUrl());
        assertEquals("v1.23.3", res.getServerVersion());
        ArgumentCaptor<KubernetesClusterCredential> captor = ArgumentCaptor.forClass(KubernetesClusterCredential.class);
        verify(credentialRepository).insert(captor.capture());
        KubernetesClusterCredential inserted = captor.getValue();
        assertEquals(K8S, inserted.getClusterCode());
        assertEquals("https://192.168.10.130:6443", inserted.getApiServerUrl(), "末尾 / 与首尾空格应被去掉");
        assertEquals("new-token", inserted.getToken());
        assertEquals(0, inserted.getVerifySsl());
        assertEquals("v1.23.3", inserted.getServerVersion());
        assertNotNull(inserted.getLastCheckTime());
    }

    @Test
    void saveShouldRejectAndNotPersistWhenProbeFails() {
        when(clusterRepository.selectByCode(K8S)).thenReturn(k8sCluster);
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(null);
        when(connectionTester.test(anyString(), anyString(), anyBoolean())).thenReturn(forbidden());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.save(saveRequest("https://a:6443", "t")));

        assertTrue(ex.getMessage().contains("缺少 pods 权限"));
        verify(credentialRepository, never()).insert(any());
        verify(credentialRepository, never()).updateById(any());
    }

    @Test
    void saveShouldReuseOldTokenWhenRequestTokenBlank() {
        when(clusterRepository.selectByCode(K8S)).thenReturn(k8sCluster);
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(existing("https://old:6443", OLD_TOKEN));
        when(connectionTester.test("https://new:6443", OLD_TOKEN, false)).thenReturn(ok());
        when(credentialRepository.selectDetailByClusterCode(K8S)).thenReturn(detail(true));

        service.save(saveRequest("https://new:6443", "   "));

        // 探测用旧 token，落库也写旧 token（保持不变）
        ArgumentCaptor<KubernetesClusterCredential> captor = ArgumentCaptor.forClass(KubernetesClusterCredential.class);
        verify(credentialRepository).updateById(captor.capture());
        assertEquals(7L, captor.getValue().getId());
        assertEquals(OLD_TOKEN, captor.getValue().getToken());
        assertEquals("https://new:6443", captor.getValue().getApiServerUrl());
        verify(credentialRepository, never()).insert(any());
    }

    @Test
    void saveShouldUseNewTokenWhenProvided() {
        when(clusterRepository.selectByCode(K8S)).thenReturn(k8sCluster);
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(existing("https://a:6443", OLD_TOKEN));
        when(connectionTester.test("https://a:6443", "fresh-token", false)).thenReturn(ok());
        when(credentialRepository.selectDetailByClusterCode(K8S)).thenReturn(detail(true));

        service.save(saveRequest("https://a:6443", "fresh-token"));

        ArgumentCaptor<KubernetesClusterCredential> captor = ArgumentCaptor.forClass(KubernetesClusterCredential.class);
        verify(credentialRepository).updateById(captor.capture());
        assertEquals("fresh-token", captor.getValue().getToken());
    }

    @Test
    void saveShouldRequireTokenWhenNoExisting() {
        when(clusterRepository.selectByCode(K8S)).thenReturn(k8sCluster);
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.save(saveRequest("https://a:6443", null)));
        assertEquals("Token 不能为空", ex.getMessage());
        verify(connectionTester, never()).test(anyString(), anyString(), anyBoolean());
    }

    @Test
    void saveShouldStripBearerPrefixCaseInsensitive() {
        when(clusterRepository.selectByCode(K8S)).thenReturn(k8sCluster);
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(null);
        when(connectionTester.test("https://a:6443", "abc.def", false)).thenReturn(ok());
        when(credentialRepository.selectDetailByClusterCode(K8S)).thenReturn(detail(true));

        service.save(saveRequest("https://a:6443", "bearer abc.def"));

        ArgumentCaptor<KubernetesClusterCredential> captor = ArgumentCaptor.forClass(KubernetesClusterCredential.class);
        verify(credentialRepository).insert(captor.capture());
        assertEquals("abc.def", captor.getValue().getToken());
    }

    @Test
    void saveShouldRejectInvalidCluster() {
        when(clusterRepository.selectByCode("ghost")).thenReturn(null);
        KubernetesClusterCredentialSaveRequest r = saveRequest("https://a:6443", "t");
        r.setClusterCode("ghost");
        BusinessException ex1 = assertThrows(BusinessException.class, () -> service.save(r));
        assertTrue(ex1.getMessage().contains("ghost"));

        when(clusterRepository.selectByCode(VM)).thenReturn(vmCluster);
        r.setClusterCode(VM);
        BusinessException ex2 = assertThrows(BusinessException.class, () -> service.save(r));
        assertTrue(ex2.getMessage().contains("vm"));
        verify(connectionTester, never()).test(anyString(), anyString(), anyBoolean());
    }

    @Test
    void saveShouldRejectInvalidUrl() {
        // 空地址在查库前就被拒绝，其余三种格式错误会查到集群后拒绝：用 lenient 避免严格桩检查
        lenient().when(clusterRepository.selectByCode(K8S)).thenReturn(k8sCluster);
        lenient().when(credentialRepository.selectByClusterCode(K8S)).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.save(saveRequest("   ", "t")));
        assertThrows(BusinessException.class, () -> service.save(saveRequest("192.168.10.130:6443", "t")));
        assertThrows(BusinessException.class, () -> service.save(saveRequest("ftp://a:6443", "t")));
        assertThrows(BusinessException.class, () -> service.save(saveRequest("https://" + "a".repeat(600), "t")));
        verify(connectionTester, never()).test(anyString(), anyString(), anyBoolean());
    }

    @Test
    void saveShouldTranslateDuplicateKey() {
        when(clusterRepository.selectByCode(K8S)).thenReturn(k8sCluster);
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(null);
        when(connectionTester.test(anyString(), anyString(), anyBoolean())).thenReturn(ok());
        ReflectionTestUtils.setField(service, "transactionOps", new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                throw new DuplicateKeyException("uk_cluster_code");
            }
        });

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.save(saveRequest("https://a:6443", "t")));
        assertEquals("凭证已存在，请刷新后重试", ex.getMessage());
    }

    // ===== 测试连接 =====

    @Test
    void testShouldUseSavedCredentialWhenOnlyClusterCodeGiven() {
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(existing("https://old:6443", OLD_TOKEN));
        when(connectionTester.test("https://old:6443", OLD_TOKEN, true)).thenReturn(ok());

        KubernetesClusterCredentialTestRequest req = new KubernetesClusterCredentialTestRequest();
        req.setClusterCode(K8S);
        req.setVerifySsl(true);

        KubernetesConnectionTestResponse res = service.test(req);

        assertTrue(res.getSuccess());
        // 只探测、不写库
        verify(credentialRepository, never()).updateById(any());
        verify(credentialRepository, never()).insert(any());
    }

    @Test
    void testShouldUseSavedTokenWhenOnlyUrlGivenWithClusterCode() {
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(existing("https://old:6443", OLD_TOKEN));
        when(connectionTester.test("https://new:6443", OLD_TOKEN, false)).thenReturn(ok());

        KubernetesClusterCredentialTestRequest req = new KubernetesClusterCredentialTestRequest();
        req.setClusterCode(K8S);
        req.setApiServerUrl("https://new:6443/");
        req.setVerifySsl(false);

        assertTrue(service.test(req).getSuccess());
    }

    @Test
    void testShouldRequireClusterCodeOrUrl() {
        KubernetesClusterCredentialTestRequest req = new KubernetesClusterCredentialTestRequest();
        req.setToken("t");
        BusinessException ex = assertThrows(BusinessException.class, () -> service.test(req));
        assertEquals("集群编码与 API Server 地址至少填写一个", ex.getMessage());

        req.setApiServerUrl("https://a:6443");
        req.setToken("  ");
        BusinessException ex2 = assertThrows(BusinessException.class, () -> service.test(req));
        assertTrue(ex2.getMessage().contains("无法确定要测试的 Token"));
    }

    @Test
    void testShouldRejectWhenSavedCredentialMissing() {
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(null);
        KubernetesClusterCredentialTestRequest req = new KubernetesClusterCredentialTestRequest();
        req.setClusterCode(K8S);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.test(req));
        assertTrue(ex.getMessage().contains("尚未配置"));
    }

    @Test
    void testShouldNotThrowButReturnFailureWhenProbeFails() {
        when(credentialRepository.selectByClusterCode(K8S)).thenReturn(existing("https://old:6443", OLD_TOKEN));
        when(connectionTester.test(anyString(), anyString(), anyBoolean())).thenReturn(forbidden());

        KubernetesClusterCredentialTestRequest req = new KubernetesClusterCredentialTestRequest();
        req.setClusterCode(K8S);
        KubernetesConnectionTestResponse res = service.test(req);

        assertFalse(res.getSuccess());
        assertEquals("FORBIDDEN", res.getStage());
    }

    // ===== 查询 =====

    @Test
    void listShouldMapDetailsWithoutToken() {
        KubernetesClusterCredentialDetail configured = detail(true);
        KubernetesClusterCredentialDetail unconfigured = detail(false);
        unconfigured.setClusterCode("k8s-sh-a-prod-01");
        when(credentialRepository.listDetail()).thenReturn(List.of(configured, unconfigured));

        List<KubernetesClusterCredentialResponse> list = service.list();

        assertEquals(2, list.size());
        assertTrue(list.get(0).getConfigured());
        assertEquals("****ken1", list.get(0).getTokenMasked());
        assertFalse(list.get(1).getConfigured());
        assertNull(list.get(1).getTokenMasked());
        assertNull(list.get(1).getApiServerUrl());
    }

    @Test
    void detailShouldReturnUnconfiguredWhenJoinMisses() {
        when(credentialRepository.selectDetailByClusterCode(K8S)).thenReturn(detail(false));
        KubernetesClusterCredentialResponse res = service.detail(K8S);
        assertFalse(res.getConfigured());
        assertEquals("prod", res.getClusterEnv());
    }

    @Test
    void detailShouldThrowWhenClusterNotFoundOrNotK8s() {
        when(credentialRepository.selectDetailByClusterCode(VM)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.detail(VM));
        assertThrows(BusinessException.class, () -> service.detail(" "));
    }
}
