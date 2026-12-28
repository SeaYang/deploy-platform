package com.seayang.deploy.service;

import com.seayang.deploy.service.bootstrap.Application;
import com.seayang.deploy.service.support.RestTestClientSupport;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * K8s 集群访问凭证端到端接口测试（真实 MySQL deploy 库 + MockWebServer 模拟 API Server，RANDOM_PORT）
 * <p>
 * 覆盖设计文档 8.1 "接口" 行：未登录 401；列表不返回 token 字段；保存成功后详情 configured=true、
 * tokenMasked 形如 ****xxxx；保存前探测失败时 HTTP 200 / code=500 且库里无记录；行级测试不写库。
 * API Server 用 MockWebServer 模拟，不依赖真实集群。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = Application.class)
@AutoConfigureRestTestClient
@Import(RestTestClientSupport.class)
class KubernetesClusterCredentialApiIntegrationTest {

    private static final String PREFIX = "smoke_";

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private MockWebServer apiServer;
    private String clusterCode;
    private String vmCode;
    private String unconfiguredCode;

    @BeforeEach
    void setUp() throws IOException {
        cleanup();
        long seed = System.nanoTime() % 1_000_000;
        clusterCode = PREFIX + "k8s_" + seed;
        vmCode = PREFIX + "vm_" + seed;
        unconfiguredCode = PREFIX + "k8s2_" + seed;
        jdbcTemplate.update("INSERT INTO cluster(code, type, env) VALUES (?, 'kubernetes', 'test')", clusterCode);
        jdbcTemplate.update("INSERT INTO cluster(code, type, env) VALUES (?, 'vm', 'test')", vmCode);
        jdbcTemplate.update("INSERT INTO cluster(code, type, env) VALUES (?, 'kubernetes', 'prod')", unconfiguredCode);

        apiServer = new MockWebServer();
        apiServer.start();
    }

    @AfterEach
    void tearDown() throws IOException {
        apiServer.shutdown();
        cleanup();
    }

    /** API Server 响应模式：pods 状态码决定第二步结果 */
    private void apiServerResponds(int podsCode) {
        apiServer.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/version")) {
                    return new MockResponse().setResponseCode(200)
                            .setBody("{\"major\":\"1\",\"minor\":\"23\",\"gitVersion\":\"v1.23.3\"}");
                }
                if (request.getPath().startsWith("/api/v1/pods")) {
                    return new MockResponse().setResponseCode(podsCode)
                            .setBody(podsCode == 200
                                    ? "{\"kind\":\"PodList\",\"items\":[]}"
                                    : "{\"kind\":\"Status\",\"reason\":\"Forbidden\",\"code\":403}");
                }
                return new MockResponse().setResponseCode(404);
            }
        });
    }

    private String apiUrl() {
        return apiServer.url("").toString().replaceAll("/+$", "");
    }

    @Test
    void fullCredentialFlowOverHttp() {
        apiServerResponds(200);

        // ===== 未配置：详情 configured=false，不抛不存在 =====
        restTestClient.get().uri("/cluster/credential/detail?clusterCode={c}", clusterCode)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.clusterCode").isEqualTo(clusterCode)
                .jsonPath("$.data.configured").isEqualTo(false)
                .jsonPath("$.data.tokenConfigured").isEqualTo(false)
                .jsonPath("$.data.apiServerUrl").isEmpty()
                .jsonPath("$.data.token").doesNotExist();

        // ===== 测试连接：成功，带版本与耗时 =====
        restTestClient.post().uri("/cluster/credential/test")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"clusterCode\":\"" + clusterCode + "\",\"apiServerUrl\":\"" + apiUrl()
                        + "\",\"token\":\"abc.def\",\"verifySsl\":false}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.success").isEqualTo(true)
                .jsonPath("$.data.stage").isEqualTo("OK")
                .jsonPath("$.data.serverVersion").isEqualTo("v1.23.3")
                .jsonPath("$.data.costMs").isNumber();

        // 测试接口不写库（K7）
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM kubernetes_cluster_credential WHERE cluster_code = ?", Integer.class, clusterCode);
        assertThat(count).isZero();

        // ===== 保存（新增）：末尾 / 与 Bearer 前缀被规范化 =====
        restTestClient.put().uri("/cluster/credential")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"clusterCode\":\"" + clusterCode + "\",\"apiServerUrl\":\"" + apiUrl()
                        + "/\",\"token\":\"Bearer abc.def\",\"verifySsl\":false}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.configured").isEqualTo(true)
                .jsonPath("$.data.tokenConfigured").isEqualTo(true)
                .jsonPath("$.data.serverVersion").isEqualTo("v1.23.3")
                .jsonPath("$.data.lastCheckTime").isNotEmpty()
                .jsonPath("$.data.token").doesNotExist()
                .jsonPath("$.data.tokenMasked").isEqualTo("****.def");

        // 库里存的是规范化后的值
        java.util.Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT api_server_url, token, verify_ssl, server_version, last_check_time FROM kubernetes_cluster_credential WHERE cluster_code = ?",
                clusterCode);
        assertThat(row.get("API_SERVER_URL")).isEqualTo(apiUrl());
        assertThat(row.get("TOKEN")).isEqualTo("abc.def");
        assertThat(row.get("SERVER_VERSION")).isEqualTo("v1.23.3");
        assertThat(row.get("LAST_CHECK_TIME")).isNotNull();

        // ===== 列表：包含已配置 / 未配置的 K8s 集群，不含 vm，不返回 token =====
        restTestClient.get().uri("/cluster/credential/list")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data[?(@.clusterCode == '" + clusterCode + "')].configured").isEqualTo(true)
                .jsonPath("$.data[?(@.clusterCode == '" + clusterCode + "')].tokenMasked").isEqualTo("****.def")
                .jsonPath("$.data[?(@.clusterCode == '" + unconfiguredCode + "')].configured").isEqualTo(false)
                .jsonPath("$.data[?(@.clusterCode == '" + vmCode + "')]").isEmpty()
                .jsonPath("$.data[*].token").isEmpty();

        // ===== 行级测试：只传 clusterCode，用库中凭证，不写库 =====
        java.util.Date before = (java.util.Date) jdbcTemplate.queryForObject(
                "SELECT last_check_time FROM kubernetes_cluster_credential WHERE cluster_code = ?",
                java.util.Date.class, clusterCode);
        restTestClient.post().uri("/cluster/credential/test")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"clusterCode\":\"" + clusterCode + "\",\"verifySsl\":false}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.success").isEqualTo(true);
        java.util.Date after = (java.util.Date) jdbcTemplate.queryForObject(
                "SELECT last_check_time FROM kubernetes_cluster_credential WHERE cluster_code = ?",
                java.util.Date.class, clusterCode);
        assertThat(after).isEqualTo(before);

        // ===== 保存（修改）：token 留空沿用旧值，只改地址 =====
        restTestClient.put().uri("/cluster/credential")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"clusterCode\":\"" + clusterCode + "\",\"apiServerUrl\":\"" + apiUrl()
                        + "\",\"token\":\"\",\"verifySsl\":false}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.tokenMasked").isEqualTo("****.def");
        String tokenInDb = jdbcTemplate.queryForObject(
                "SELECT token FROM kubernetes_cluster_credential WHERE cluster_code = ?", String.class, clusterCode);
        assertThat(tokenInDb).isEqualTo("abc.def");
    }

    @Test
    void saveShouldRejectWhenProbeForbiddenAndNotPersist() {
        apiServerResponds(403);

        restTestClient.put().uri("/cluster/credential")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"clusterCode\":\"" + clusterCode + "\",\"apiServerUrl\":\"" + apiUrl()
                        + "\",\"token\":\"cd-client-token\",\"verifySsl\":false}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").value((String m) -> assertThat(m)
                        .contains("连接测试失败")
                        .contains("pods"));

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM kubernetes_cluster_credential WHERE cluster_code = ?", Integer.class, clusterCode);
        assertThat(count).isZero();
    }

    @Test
    void testShouldReportForbiddenWithVersionAndUnreachableAsConnect() {
        // 403：第一步通过拿版本，第二步权限不足
        apiServerResponds(403);
        restTestClient.post().uri("/cluster/credential/test")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"apiServerUrl\":\"" + apiUrl() + "\",\"token\":\"t\",\"verifySsl\":false}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.success").isEqualTo(false)
                .jsonPath("$.data.stage").isEqualTo("FORBIDDEN")
                .jsonPath("$.data.serverVersion").isEqualTo("v1.23.3")
                .jsonPath("$.data.message").value((String m) -> assertThat(m).contains("pods").contains("Forbidden"));

        // 地址不可达：CONNECT，提示检查地址
        restTestClient.post().uri("/cluster/credential/test")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"apiServerUrl\":\"http://127.0.0.1:1\",\"token\":\"t\",\"verifySsl\":false}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.success").isEqualTo(false)
                .jsonPath("$.data.stage").isEqualTo("CONNECT")
                .jsonPath("$.data.message").isEqualTo("无法连接到 API Server，请检查地址、网络与防火墙");
    }

    @Test
    void shouldRejectInvalidInputsWithoutProbing() {
        // vm 集群不能配凭证（K1）
        restTestClient.put().uri("/cluster/credential")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"clusterCode\":\"" + vmCode + "\",\"apiServerUrl\":\"https://a:6443\",\"token\":\"t\",\"verifySsl\":true}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").value((String m) -> assertThat(m).contains("不是 K8s 类型"));

        // 地址格式错误（K2）
        restTestClient.put().uri("/cluster/credential")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"clusterCode\":\"" + clusterCode + "\",\"apiServerUrl\":\"192.168.10.130:6443\",\"token\":\"t\",\"verifySsl\":true}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("API Server 地址必须以 http:// 或 https:// 开头");

        // 新增时 token 必填（K3）
        restTestClient.put().uri("/cluster/credential")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"clusterCode\":\"" + clusterCode + "\",\"apiServerUrl\":\"https://a:6443\",\"verifySsl\":true}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("Token 不能为空");

        // 测试接口：clusterCode 与 apiServerUrl 都空（K10）
        restTestClient.post().uri("/cluster/credential/test")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"token\":\"t\",\"verifySsl\":true}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("集群编码与 API Server 地址至少填写一个");

        // 测试接口：未配置凭证的集群做行级测试
        restTestClient.post().uri("/cluster/credential/test")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"clusterCode\":\"" + unconfiguredCode + "\",\"verifySsl\":true}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").value((String m) -> assertThat(m).contains("尚未配置"));
    }

    @Test
    void listAndDetailShouldRequireLogin() {
        // 默认头由 RestTestClientSupport 附加；显式传空值覆盖，模拟未登录
        restTestClient.get().uri("/cluster/credential/list")
                .header(com.seayang.deploy.common.auth.UserIdFilter.HEADER_USER_ID, "")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(401);

        restTestClient.get().uri("/cluster/credential/detail?clusterCode=x")
                .header(com.seayang.deploy.common.auth.UserIdFilter.HEADER_USER_ID, "")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(401);
    }

    private void cleanup() {
        jdbcTemplate.update("DELETE FROM kubernetes_cluster_credential WHERE cluster_code LIKE ?", PREFIX + "%");
        jdbcTemplate.update("DELETE FROM cluster WHERE code LIKE ?", PREFIX + "%");
    }
}
