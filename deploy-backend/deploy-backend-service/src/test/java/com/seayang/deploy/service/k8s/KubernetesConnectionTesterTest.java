package com.seayang.deploy.service.k8s;

import com.seayang.deploy.common.constants.KubernetesClusterCredentialConstants;
import com.seayang.deploy.facade.response.KubernetesConnectionTestResponse;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.ConnectException;

import javax.net.ssl.SSLHandshakeException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * K8s 连接探测单元测试（MockWebServer 模拟 API Server 的 /version 与 /api/v1/pods）
 * <p>
 * 覆盖设计文档 8.1 "探测" 行：连接拒绝 → CONNECT；pods 401 → AUTH；pods 403 → FORBIDDEN；
 * 全部通过 → OK 且解析出 serverVersion；第一步通过、第二步失败时 serverVersion 仍有值；
 * /version 返回 401 → CONNECT 且提示匿名访问被禁。
 */
class KubernetesConnectionTesterTest {

    private static final String VERSION_BODY = "{\"major\":\"1\",\"minor\":\"23\",\"gitVersion\":\"v1.23.3\"}";

    private MockWebServer server;
    private KubernetesConnectionTester tester;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        KubernetesClientProperties properties = new KubernetesClientProperties();
        properties.setConnectTimeoutMs(2_000);
        properties.setReadTimeoutMs(2_000);
        KubernetesClientFactory factory = new KubernetesClientFactory();
        ReflectionTestUtils.setField(factory, "properties", properties);
        tester = new KubernetesConnectionTester();
        ReflectionTestUtils.setField(tester, "factory", factory);
    }

    @AfterEach
    void tearDown() throws IOException {
        server.shutdown();
    }

    private String baseUrl() {
        return server.url("").toString().replaceAll("/+$", "");
    }

    /** 按 path 分发：/version 与 /api/v1/pods 分别返回预设响应，并校验请求头中的 Bearer token */
    private void enqueue(String versionResponse, String podsResponse) {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                String auth = request.getHeader("Authorization");
                if (request.getPath().startsWith("/version")) {
                    return new MockResponse().setResponseCode(200).setBody(versionResponse);
                }
                if (request.getPath().startsWith("/api/v1/pods")) {
                    assertEquals("Bearer test-token", auth, "listPods 应携带 Bearer token");
                    return new MockResponse().setResponseCode(200).setBody(podsResponse);
                }
                return new MockResponse().setResponseCode(404);
            }
        });
    }

    private void enqueueStatus(String path, int code, String body) {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith(path)) {
                    return new MockResponse().setResponseCode(code).setBody(body);
                }
                return new MockResponse().setResponseCode(200).setBody(VERSION_BODY);
            }
        });
    }

    @Test
    void okWhenBothStepsPass() {
        enqueue(VERSION_BODY, "{\"kind\":\"NodeList\",\"items\":[{\"metadata\":{\"name\":\"k8s-master\"}}]}");

        KubernetesConnectionTestResponse res = tester.test(baseUrl(), "test-token", false);

        assertTrue(res.getSuccess());
        assertEquals(KubernetesClusterCredentialConstants.STAGE_OK, res.getStage());
        assertEquals("v1.23.3", res.getServerVersion());
        assertEquals(KubernetesClusterCredentialConstants.MSG_TEST_SUCCESS, res.getMessage());
        assertNotNull(res.getCostMs());
    }

    @Test
    void connectStageWhenServerUnreachable() {
        // 指向一个必然拒绝连接的端口（MockWebServer 关闭后端口不可达）
        String url = baseUrl();
        try {
            server.shutdown();
        } catch (IOException ignored) {
        }
        KubernetesConnectionTestResponse res = tester.test(url, "test-token", false);

        assertFalse(res.getSuccess());
        assertEquals(KubernetesClusterCredentialConstants.STAGE_CONNECT, res.getStage());
        assertEquals(KubernetesClusterCredentialConstants.MSG_CONNECT_FAILED, res.getMessage());
        assertNull(res.getServerVersion());
    }

    @Test
    void authStageWhenPodsReturn401() {
        enqueueStatus("/api/v1/pods", 401,
                "{\"kind\":\"Status\",\"status\":\"Failure\",\"reason\":\"Unauthorized\",\"code\":401}");

        KubernetesConnectionTestResponse res = tester.test(baseUrl(), "test-token", false);

        assertFalse(res.getSuccess());
        assertEquals(KubernetesClusterCredentialConstants.STAGE_AUTH, res.getStage());
        assertEquals(KubernetesClusterCredentialConstants.MSG_AUTH_FAILED, res.getMessage());
        // 第一步已通过，版本仍有值，便于前端提示"地址通了但 Token 有问题"
        assertEquals("v1.23.3", res.getServerVersion());
    }

    @Test
    void forbiddenStageWhenPodsReturn403() {
        enqueueStatus("/api/v1/pods", 403,
                "{\"kind\":\"Status\",\"status\":\"Failure\",\"reason\":\"Forbidden\","
                        + "\"message\":\"pods is forbidden: User \\\"system:serviceaccount:argo-rollouts:rollouts-cd-client\\\" cannot list resource \\\"pods\\\"\",\"code\":403}");

        KubernetesConnectionTestResponse res = tester.test(baseUrl(), "test-token", false);

        assertFalse(res.getSuccess());
        assertEquals(KubernetesClusterCredentialConstants.STAGE_FORBIDDEN, res.getStage());
        assertTrue(res.getMessage().startsWith(KubernetesClusterCredentialConstants.MSG_FORBIDDEN));
        assertTrue(res.getMessage().contains("Forbidden"), "应带出 reason 便于定位");
        assertEquals("v1.23.3", res.getServerVersion());
    }

    @Test
    void connectStageWhenVersionReturns401() {
        // 加固集群可能关闭匿名访问 /version
        enqueueStatus("/version", 401, "{\"kind\":\"Status\",\"code\":401}");

        KubernetesConnectionTestResponse res = tester.test(baseUrl(), "test-token", false);

        assertFalse(res.getSuccess());
        assertEquals(KubernetesClusterCredentialConstants.STAGE_CONNECT, res.getStage());
        assertEquals(KubernetesClusterCredentialConstants.MSG_VERSION_UNAUTHORIZED, res.getMessage());
        assertNull(res.getServerVersion());
    }

    @Test
    void unknownStageWhenVersionReturns500() {
        enqueueStatus("/version", 500, "boom");

        KubernetesConnectionTestResponse res = tester.test(baseUrl(), "test-token", false);

        assertFalse(res.getSuccess());
        assertEquals(KubernetesClusterCredentialConstants.STAGE_UNKNOWN, res.getStage());
        assertTrue(res.getMessage().contains("500"));
    }

    @Test
    void translatorShouldClassifySslAndConnectFailures() {
        SSLHandshakeException ssl = new SSLHandshakeException("pkix path building failed");
        assertTrue(KubernetesErrorTranslator.isSslFailure(ssl));
        assertTrue(KubernetesErrorTranslator.isSslFailure(new RuntimeException("wrapped", ssl)));
        assertEquals(KubernetesClusterCredentialConstants.MSG_SSL_FAILED,
                KubernetesErrorTranslator.versionMessage(ssl));
        assertEquals(KubernetesClusterCredentialConstants.MSG_SSL_FAILED,
                KubernetesErrorTranslator.authMessage(ssl));

        ConnectException connect = new ConnectException("Connection refused");
        assertTrue(KubernetesErrorTranslator.isConnectFailure(connect));
        assertEquals(KubernetesClusterCredentialConstants.MSG_CONNECT_FAILED,
                KubernetesErrorTranslator.versionMessage(connect));

        assertFalse(KubernetesErrorTranslator.isSslFailure(new RuntimeException("plain")));
    }
}
