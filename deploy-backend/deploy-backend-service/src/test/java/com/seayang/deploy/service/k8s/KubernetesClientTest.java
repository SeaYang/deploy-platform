package com.seayang.deploy.service.k8s;

import com.seayang.deploy.common.constants.KubernetesClusterCredentialConstants;
import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.common.exception.KubernetesClientException;
import com.seayang.deploy.dao.entity.KubernetesClusterCredential;
import com.seayang.deploy.dao.repository.KubernetesClusterCredentialRepository;
import io.kubernetes.client.openapi.ApiClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * KubernetesClient 单元测试：懒加载缓存、凭证缺失抛异常、执行器路径异常翻译
 */
@ExtendWith(MockitoExtension.class)
class KubernetesClientTest {

    private static final String SECRET = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJzZWNyZXQtc2EifQ.sig-part-xyz";

    @Mock
    private KubernetesClientFactory factory;

    @Mock
    private KubernetesClusterCredentialRepository credentialRepository;

    private KubernetesClient kubernetesClient;
    private MockWebServer server;

    @BeforeEach
    void setUp() throws IOException {
        kubernetesClient = new KubernetesClient();
        ReflectionTestUtils.setField(kubernetesClient, "factory", factory);
        ReflectionTestUtils.setField(kubernetesClient, "credentialRepository", credentialRepository);
        server = new MockWebServer();
        server.start();
    }

    @AfterEach
    void tearDown() throws IOException {
        server.shutdown();
    }

    private KubernetesClusterCredential credential(String url, String token) {
        KubernetesClusterCredential c = new KubernetesClusterCredential();
        c.setClusterCode("k8s-hz-a-prod-01");
        c.setApiServerUrl(url);
        c.setToken(token);
        c.setVerifySsl(0);
        return c;
    }

    @Test
    void getApiClientShouldBuildOnceAndReuse() {
        ApiClient built = new ApiClient();
        when(credentialRepository.selectByClusterCode("k8s-hz-a-prod-01")).thenReturn(credential("https://a:6443", "t"));
        when(factory.create(anyString(), anyString(), anyBoolean())).thenReturn(built);

        ApiClient first = kubernetesClient.getApiClient("k8s-hz-a-prod-01");
        ApiClient second = kubernetesClient.getApiClient("k8s-hz-a-prod-01");

        assertSame(built, first);
        assertSame(built, second);
        verify(factory, times(1)).create("https://a:6443", "t", false);
        verify(credentialRepository, times(1)).selectByClusterCode("k8s-hz-a-prod-01");
    }

    @Test
    void getApiClientShouldThrowWhenCredentialMissing() {
        when(credentialRepository.selectByClusterCode("ghost")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> kubernetesClient.getApiClient("ghost"));
        assertTrue(ex.getMessage().contains("ghost"));
        assertTrue(ex.getMessage().contains("尚未配置"));
        // 抛异常后 map 不留痕迹：配置好凭证后再访问会重新构建
        ApiClient built = new ApiClient();
        when(credentialRepository.selectByClusterCode("ghost")).thenReturn(credential("https://g:6443", "t"));
        when(factory.create(anyString(), anyString(), anyBoolean())).thenReturn(built);
        assertSame(built, kubernetesClient.getApiClient("ghost"));
    }

    @Test
    void getServerVersionShouldReturnGitVersion() {
        server.enqueue(new MockResponse().setBody("{\"gitVersion\":\"v1.23.3\"}"));
        String url = server.url("").toString().replaceAll("/+$", "");
        when(credentialRepository.selectByClusterCode("k8s")).thenReturn(credential(url, SECRET));
        when(factory.create(anyString(), anyString(), anyBoolean()))
                .thenAnswer(inv -> new ApiClient().setBasePath(inv.getArgument(0)));

        assertEquals("v1.23.3", kubernetesClient.getServerVersion("k8s"));
    }

    @Test
    void getServerVersionShouldWrapApiExceptionWithStageAndNoToken() {
        server.enqueue(new MockResponse().setResponseCode(403).setBody("{\"reason\":\"Forbidden\"}"));
        String url = server.url("").toString().replaceAll("/+$", "");
        when(credentialRepository.selectByClusterCode("k8s")).thenReturn(credential(url, SECRET));
        when(factory.create(anyString(), anyString(), anyBoolean()))
                .thenAnswer(inv -> new ApiClient().setBasePath(inv.getArgument(0)));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> kubernetesClient.getServerVersion("k8s"));

        assertEquals(403, ex.getHttpStatus());
        // /version 返回 401 / 403 归为 CONNECT（匿名访问被禁，见设计文档 4.4）
        assertEquals(KubernetesClusterCredentialConstants.STAGE_CONNECT, ex.getStage());
        assertFalse(ex.getMessage().contains(SECRET), "异常信息不得包含 token");
        assertTrue(ex.getMessage().contains("403"));
    }

    @Test
    void getServerVersionShouldWrapNetworkFailureAsConnectStage() {
        String url = server.url("").toString().replaceAll("/+$", "");
        try {
            server.shutdown();
        } catch (IOException ignored) {
        }
        when(credentialRepository.selectByClusterCode("k8s")).thenReturn(credential(url, SECRET));
        when(factory.create(anyString(), anyString(), anyBoolean()))
                .thenAnswer(inv -> new ApiClient().setBasePath(inv.getArgument(0)));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> kubernetesClient.getServerVersion("k8s"));

        assertEquals(KubernetesClusterCredentialConstants.STAGE_CONNECT, ex.getStage());
        assertFalse(ex.getMessage().contains(SECRET), "异常信息不得包含 token");
    }
}
