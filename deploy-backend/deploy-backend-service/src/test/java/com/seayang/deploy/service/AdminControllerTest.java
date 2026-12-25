package com.seayang.deploy.service;

import com.seayang.deploy.service.bootstrap.Application;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * Admin 健康检查接口测试
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = Application.class)
@AutoConfigureRestTestClient
class AdminControllerTest {

    @Autowired
    private RestTestClient restTestClient;

    @Test
    void healthShouldReturnUp() {
        restTestClient.get()
                .uri("/admin/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.appId").isEqualTo("deploy-backend")
                .jsonPath("$.data.status").isEqualTo("UP")
                .jsonPath("$.data.version").isEqualTo("1.0.0");
    }
}
