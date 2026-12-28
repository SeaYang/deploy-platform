package com.seayang.deploy.service.k8s;

import io.kubernetes.client.openapi.ApiClient;
import io.kubernetes.client.openapi.auth.ApiKeyAuth;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * KubernetesClientFactory 单元测试：basePath / apiKey / apiKeyPrefix / verifySsl / 超时设置
 */
class KubernetesClientFactoryTest {

    private KubernetesClientFactory factory(int connectMs, int readMs) {
        KubernetesClientProperties properties = new KubernetesClientProperties();
        properties.setConnectTimeoutMs(connectMs);
        properties.setReadTimeoutMs(readMs);
        properties.setUserAgent("deploy-platform-test");
        KubernetesClientFactory factory = new KubernetesClientFactory();
        ReflectionTestUtils.setField(factory, "properties", properties);
        return factory;
    }

    @Test
    void createShouldConfigureAllClientParameters() {
        ApiClient client = factory(5_000, 20_000)
                .create("https://192.168.10.130:6443", "my-token", false);

        assertEquals("https://192.168.10.130:6443", client.getBasePath());
        assertFalse(client.isVerifyingSsl());
        // client-java 将 bearer 认证注册为 "BearerToken"，实际请求头为 authorization: Bearer <token>
        ApiKeyAuth auth = (ApiKeyAuth) client.getAuthentication("BearerToken");
        assertEquals("my-token", auth.getApiKey());
        assertEquals("Bearer", auth.getApiKeyPrefix());
        assertEquals("header", auth.getLocation());
        assertEquals("authorization", auth.getParamName());
        assertEquals(5_000, client.getConnectTimeout());
        assertEquals(20_000, client.getReadTimeout());
    }

    @Test
    void createShouldKeepSslVerificationWhenRequested() {
        ApiClient client = factory(10_000, 30_000).create("https://a:6443", "t", true);
        assertTrue(client.isVerifyingSsl());
    }

    @Test
    void propertiesShouldHaveDocumentedDefaults() {
        KubernetesClientProperties properties = new KubernetesClientProperties();
        assertEquals(10_000, properties.getConnectTimeoutMs());
        assertEquals(30_000, properties.getReadTimeoutMs());
        assertEquals("deploy-platform", properties.getUserAgent());
    }
}
