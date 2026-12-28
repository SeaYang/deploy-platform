package com.seayang.deploy.service.k8s;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * K8s 客户端连接参数（application.yml 的 kubernetes.client.*），所有集群共用一套
 */
@Data
@Component
@ConfigurationProperties(prefix = "kubernetes.client")
public class KubernetesClientProperties {

    /** 建立连接超时（毫秒），默认 10 秒 */
    private int connectTimeoutMs = 10_000;

    /** 读取响应超时（毫秒），默认 30 秒 */
    private int readTimeoutMs = 30_000;

    /** 请求头 User-Agent，便于 API Server 侧审计区分来源 */
    private String userAgent = "deploy-platform";
}
