package com.seayang.deploy.service.support;

import com.seayang.deploy.common.auth.UserIdFilter;
import org.springframework.boot.resttestclient.autoconfigure.RestTestClientBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 接口测试公共配置。
 * <p>
 * 业务接口（应用 / 集群 / 部署规格）均要求登录态（请求头 {@code x-user-id}），
 * 这里给测试用 {@code RestTestClient} 统一加默认登录头，使既有 CRUD 集成测试无需逐个补头。
 * 登录态拦截行为由 {@code LoginStateApiIntegrationTest} 单独验证（显式覆盖 / 移除该头）。
 */
@Configuration
public class RestTestClientSupport {

    /** 测试用登录用户 */
    public static final String TEST_USER = "tester";

    @Bean
    public RestTestClientBuilderCustomizer loginHeaderCustomizer() {
        return builder -> builder.defaultHeader(UserIdFilter.HEADER_USER_ID, TEST_USER);
    }
}
