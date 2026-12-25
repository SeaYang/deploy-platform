package com.seayang.deploy.service;

import com.seayang.deploy.service.bootstrap.Application;
import com.seayang.deploy.service.support.RestTestClientSupport;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 应用 / 集群 / 关联 端到端接口测试（真实 MySQL deploy 库，RANDOM_PORT）
 * <p>
 * 覆盖完整 HTTP 链路：Controller → Service → Repository → MySQL，验证 JSON 序列化、
 * 参数校验与业务异常（BusinessException → Result.code=1）。
 * 测试数据使用 smoke_ 前缀，结束后物理清理。
 * <p>
 * 业务接口要求登录态：由 {@link RestTestClientSupport} 统一附加 {@code x-user-id} 默认头。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = Application.class)
@AutoConfigureRestTestClient
@Import(RestTestClientSupport.class)
class AppClusterRelationApiIntegrationTest {

    private static final String PREFIX = "smoke_";

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String appName;
    private String k8sCode;
    private String vmCode;
    private Long relationId;

    @BeforeEach
    void setUp() {
        cleanup();
        long seed = System.nanoTime() % 1_000_000;
        appName = PREFIX + "order_" + seed;
        k8sCode = PREFIX + "k8s_" + seed;
        vmCode = PREFIX + "vm_" + seed;
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    @Test
    void fullCrudFlowOverHttp() {
        // ===== 应用：新增 → 查询 → 重复拒绝 =====
        restTestClient.post().uri("/app")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"appName\":\"" + appName + "\",\"programmingLanguage\":\"Java\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.appName").isEqualTo(appName)
                .jsonPath("$.data.programmingLanguage").isEqualTo("Java")
                .jsonPath("$.data.id").isNotEmpty()
                // 全局 Jackson date-format：Date 直接序列化为 yyyy-MM-dd HH:mm:ss，前端无需再转
                .jsonPath("$.data.createTime").value((String s) ->
                        org.assertj.core.api.Assertions.assertThat(s)
                                .matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));

        restTestClient.post().uri("/app")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"appName\":\"" + appName + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("应用名称已存在：" + appName);

        restTestClient.get().uri("/app/detail?appName={n}", appName)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.appName").isEqualTo(appName);

        // 必填校验
        restTestClient.post().uri("/app")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"appName\":\"  \"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("应用名称不能为空");

        // 编程语言枚举校验：框架 / 运行时名应被拒绝
        restTestClient.post().uri("/app")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"appName\":\"" + PREFIX + "bad-lang\",\"programmingLanguage\":\"Node.js\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("编程语言不合法：Node.js，可选值 Java / Go / JavaScript");

        // 编程语言下拉选项接口
        restTestClient.get().uri("/app/languages").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.length()").isEqualTo(3)
                .jsonPath("$.data[0].code").isEqualTo("Java")
                .jsonPath("$.data[2].code").isEqualTo("JavaScript");

        // ===== 集群：新增 K8s + VM → 枚举非法拒绝 → 重复拒绝 =====
        restTestClient.post().uri("/cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"" + k8sCode + "\",\"type\":\"kubernetes\",\"env\":\"prod\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.code").isEqualTo(k8sCode)
                .jsonPath("$.data.type").isEqualTo("kubernetes")
                .jsonPath("$.data.env").isEqualTo("prod");

        restClientCreateVmCluster();

        restTestClient.post().uri("/cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"" + k8sCode + "-x\",\"type\":\"k8s\",\"env\":\"prod\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("集群类型不合法：k8s，可选值 kubernetes / vm / bare_metal");

        restTestClient.post().uri("/cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"" + k8sCode + "\",\"type\":\"kubernetes\",\"env\":\"prod\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("集群编码已存在：" + k8sCode);

        // 枚举选项接口
        restTestClient.get().uri("/cluster/types").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.length()").isEqualTo(3)
                .jsonPath("$.data[0].code").isEqualTo("kubernetes");
        restTestClient.get().uri("/cluster/envs").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.length()").isEqualTo(2)
                .jsonPath("$.data[1].code").isEqualTo("prod");

        // ===== 关联：新增 → 查询（JOIN 派生 env）→ 修改 → 解除 → 重绑 =====
        restTestClient.post().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body(relationBody(appName, k8sCode, "500m", "512Mi", "2", "2Gi", 3))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.appName").isEqualTo(appName)
                .jsonPath("$.data.clusterCode").isEqualTo(k8sCode)
                .jsonPath("$.data.requestsCpu").isEqualTo("500m")
                .jsonPath("$.data.replicas").isEqualTo(3)
                .jsonPath("$.data.clusterEnv").isEqualTo("prod")
                .jsonPath("$.data.clusterType").isEqualTo("kubernetes");

        relationId = jdbcTemplate.queryForObject(
                "SELECT id FROM app_kubernetes_cluster WHERE app_name = ? AND cluster_code = ? AND deleted = 0",
                Long.class, appName, k8sCode);
        assertThat(relationId).isNotNull();

        // 非 K8s 集群拒绝（决策 R3）
        restTestClient.post().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body(relationBody(appName, vmCode, "500m", "512Mi", "2", "2Gi", 3))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("集群不是 K8s 类型，无法绑定：" + vmCode + "（type=vm）");

        // 重复关联拒绝（决策 R2）
        restTestClient.post().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body(relationBody(appName, k8sCode, "1", "1Gi", "2", "2Gi", 1))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("应用在该集群上的部署规格已存在：" + appName + " @ " + k8sCode);

        // 规格缺字段拒绝（决策 R8）：换一个未绑定的 K8s 集群，避免先命中"已存在"校验
        String k8sCode2 = k8sCode + "-2";
        restTestClient.post().uri("/cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"" + k8sCode2 + "\",\"type\":\"kubernetes\",\"env\":\"test\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.code").isEqualTo(200);

        restTestClient.post().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body(relationBody(appName, k8sCode2, null, "512Mi", "2", "2Gi", 3))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("部署规格字段不能为空：requestsCpu");

        // Quantity 非法拒绝（决策 R7）
        restTestClient.post().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body(relationBody(appName, k8sCode2, "500mm", "512Mi", "2", "2Gi", 3))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("K8s Quantity 格式不合法：requestsCpu=500mm");

        // 副本数为负拒绝
        restTestClient.post().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body(relationBody(appName, k8sCode2, "500m", "512Mi", "2", "2Gi", -1))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("副本数必须为大于等于 0 的整数");

        // 应用不存在拒绝（决策 R3）
        restTestClient.post().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body(relationBody(PREFIX + "ghost_app", k8sCode2, "500m", "512Mi", "2", "2Gi", 3))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("应用不存在：" + PREFIX + "ghost_app");

        // 集群不存在拒绝（决策 R3）
        restTestClient.post().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body(relationBody(appName, PREFIX + "ghost_cluster", "500m", "512Mi", "2", "2Gi", 3))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("集群不存在：" + PREFIX + "ghost_cluster");

        // 修改规格
        restTestClient.put().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"id\":" + relationId + ",\"requestsCpu\":\"1\",\"requestsMemory\":\"1Gi\","
                        + "\"limitsCpu\":\"4\",\"limitsMemory\":\"4Gi\",\"replicas\":5}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.requestsCpu").isEqualTo("1")
                .jsonPath("$.data.replicas").isEqualTo(5)
                .jsonPath("$.data.appName").isEqualTo(appName);

        // 详情 + 列表（JOIN 派生 env）
        restTestClient.get().uri("/app-kubernetes-cluster/{id}", relationId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.clusterEnv").isEqualTo("prod");

        restTestClient.get().uri("/app-kubernetes-cluster/list?appName={n}", appName)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.length()").isEqualTo(1)
                .jsonPath("$.data[0].clusterCode").isEqualTo(k8sCode);

        restTestClient.get().uri("/app-kubernetes-cluster/list-by-cluster?clusterCode={c}", k8sCode)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.length()").isEqualTo(1)
                .jsonPath("$.data[0].appName").isEqualTo(appName);

        // 分页 + 按环境过滤
        restTestClient.get().uri("/app-kubernetes-cluster/page?appName={n}&env=prod", appName)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.total").isEqualTo(1)
                .jsonPath("$.data.records[0].clusterEnv").isEqualTo("prod");

        restTestClient.get().uri("/app-kubernetes-cluster/page?appName={n}&env=test", appName)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.total").isEqualTo(0);

        // 解除关联（逻辑删除）→ 查不到 → 可重新绑定（决策 R5）
        restTestClient.delete().uri("/app-kubernetes-cluster/{id}", relationId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);

        restTestClient.get().uri("/app-kubernetes-cluster/{id}", relationId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("关联关系不存在：" + relationId);

        Integer deletedFlag = jdbcTemplate.queryForObject(
                "SELECT deleted FROM app_kubernetes_cluster WHERE id = ?", Integer.class, relationId);
        assertThat(deletedFlag).isEqualTo(1);

        restTestClient.post().uri("/app-kubernetes-cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body(relationBody(appName, k8sCode, "250m", "256Mi", "1", "1Gi", 1))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.replicas").isEqualTo(1);

        // ===== 集群分页 / 下拉 =====
        // code 为模糊匹配：k8sCode 与 k8sCode-2 均命中
        restTestClient.get().uri("/cluster/page?code={c}", k8sCode)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.total").isEqualTo(2);

        // 精确环境过滤：k8sCode 为 prod，k8sCode-2 为 test
        restTestClient.get().uri("/cluster/page?code={c}&env=prod", k8sCode)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.total").isEqualTo(1)
                .jsonPath("$.data.records[0].code").isEqualTo(k8sCode);

        restTestClient.get().uri("/cluster/options?type=kubernetes")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);

        // ===== 应用分页（模糊匹配，不传过滤参数时不应 NPE）=====
        restTestClient.get().uri("/app/page?appName={n}", appName)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.total").isEqualTo(1)
                .jsonPath("$.data.records[0].appName").isEqualTo(appName);

        restTestClient.get().uri("/app/page")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);

        restTestClient.get().uri("/app/options")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);
    }

    @Test
    void getByIdShouldReturnBusinessErrorWhenNotExist() {
        restTestClient.get().uri("/app/{id}", 999999999L)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("应用不存在");

        restTestClient.get().uri("/cluster/{id}", 999999999L)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("集群不存在");
    }

    private void restClientCreateVmCluster() {
        restTestClient.post().uri("/cluster")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"" + vmCode + "\",\"type\":\"vm\",\"env\":\"test\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);
    }

    private static String relationBody(String app, String cluster, String reqCpu, String reqMem,
                                       String limCpu, String limMem, int replicas) {
        return "{\"appName\":\"" + app + "\",\"clusterCode\":\"" + cluster + "\","
                + "\"requestsCpu\":" + json(reqCpu) + ",\"requestsMemory\":" + json(reqMem) + ","
                + "\"limitsCpu\":" + json(limCpu) + ",\"limitsMemory\":" + json(limMem) + ","
                + "\"replicas\":" + replicas + "}";
    }

    private static String json(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private void cleanup() {
        jdbcTemplate.update("DELETE FROM app_kubernetes_cluster WHERE app_name LIKE ? OR cluster_code LIKE ?",
                PREFIX + "%", PREFIX + "%");
        jdbcTemplate.update("DELETE FROM app WHERE app_name LIKE ?", PREFIX + "%");
        jdbcTemplate.update("DELETE FROM cluster WHERE code LIKE ?", PREFIX + "%");
    }
}
