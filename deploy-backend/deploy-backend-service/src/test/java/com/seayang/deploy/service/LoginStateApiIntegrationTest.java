package com.seayang.deploy.service;

import com.seayang.deploy.common.auth.UserIdFilter;
import com.seayang.deploy.service.bootstrap.Application;
import com.seayang.deploy.service.support.RestTestClientSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 登录态校验接口测试（RANDOM_PORT，真实 HTTP 链路）
 * <p>
 * 验证 {@code @RequireLogin} + {@code LoginAspect} 的行为：
 * <ul>
 *   <li>未带 {@code x-user-id} 访问业务接口 → HTTP 200 + code=401；</li>
 *   <li>带 {@code x-user-id}（header 或 query param）→ 正常放行；</li>
 *   <li>健康检查接口不要求登录。</li>
 * </ul>
 * 与 pipeline-server 的约定一致：未登录以业务码 401 表达，HTTP 状态仍为 200。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = Application.class)
@AutoConfigureRestTestClient
class LoginStateApiIntegrationTest {

    private static final String UNAUTHORIZED_MESSAGE = "未登录或登录态已过期";

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * 匿名请求：显式把 {@code x-user-id} 置为空串。
     * <p>
     * 不能用 {@code headers(h -> h.remove(...))}：RestTestClient 的默认头是在请求头缺失时补上的，
     * remove 之后默认头仍会被重新加入；显式给空串则会被后端 isBlank 判定为未登录。
     */
    private RestTestClient.RequestHeadersSpec<?> anonymous(RestTestClient.RequestHeadersSpec<?> spec) {
        return spec.header(UserIdFilter.HEADER_USER_ID, "");
    }

    @Test
    void businessApisWithoutUserShouldReturn401() {
        String[][] cases = {
                {"/app/page"},
                {"/app/options"},
                {"/app/languages"},
                {"/cluster/page"},
                {"/cluster/types"},
                {"/app-kubernetes-cluster/page"},
                {"/cron-job/page"},
                {"/cron-job/log/page"},
        };
        for (String[] c : cases) {
            anonymous(restTestClient.get().uri(c[0]))
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.code").isEqualTo(401)
                    .jsonPath("$.message").isEqualTo(UNAUTHORIZED_MESSAGE)
                    .jsonPath("$.data").doesNotExist();
        }
    }

    @Test
    void blankUserHeaderShouldReturn401() {
        restTestClient.get().uri("/app/page")
                .header(UserIdFilter.HEADER_USER_ID, "   ")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(401);
    }

    @Test
    void writeApiWithoutUserShouldReturn401() {
        // 需带合法 JSON 体：Controller 的参数解析（@RequestBody 反序列化）先于切面执行，
        // 无 body 会先触发 HttpMessageNotReadableException（500），无法验证登录态拦截
        anonymous(restTestClient.post().uri("/app")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"appName\":\"login_probe_app\",\"programmingLanguage\":\"Java\"}"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(401);
        // 拦截先于业务执行，不应产生任何数据
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM app WHERE app_name = ?", Long.class, "login_probe_app")).isZero();
    }

    @Test
    void userHeaderShouldPass() {
        restTestClient.get().uri("/app/languages")
                .header(UserIdFilter.HEADER_USER_ID, "alice")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.length()").isEqualTo(3);
    }

    @Test
    void userQueryParameterShouldPass() {
        restTestClient.get().uri("/app/languages?{k}={v}", UserIdFilter.HEADER_USER_ID, "bob")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);
    }

    @Test
    void defaultTestHeaderFromSupportShouldPass() {
        restTestClient.get().uri("/cluster/envs")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);
    }

    @Test
    void healthShouldNotRequireLogin() {
        anonymous(restTestClient.get().uri("/admin/health"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.status").isEqualTo("UP");
    }

    @TestConfiguration
    @Import(RestTestClientSupport.class)
    static class Config {
    }
}
