package com.seayang.deploy.service.k8s;

import com.seayang.deploy.common.constants.KubernetesClusterCredentialConstants;
import io.kubernetes.client.openapi.ApiClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * K8s ApiClient 工厂（无状态）：输入连接参数，输出配置完成的 ApiClient
 * <p>
 * 不注册 Spring Bean 形态的 ApiClient：凭证在库里、集群有多个，启动时无法确定连接参数。
 * 本类只负责"按参数构建"，缓存与懒加载由 {@link KubernetesClient} 负责，探测用临时客户端由
 * {@link KubernetesConnectionTester} 负责调用后丢弃。
 */
@Component
public class KubernetesClientFactory {

    @Autowired
    private KubernetesClientProperties properties;

    /**
     * 按连接参数构建 ApiClient。
     *
     * @param apiServerUrl API Server 地址（不含末尾 /）
     * @param token        ServiceAccount Token（不含 "Bearer " 前缀）
     * @param verifySsl    是否校验证书；false 时 ApiClient 自行装配 trust-all TrustManager 与放宽的 HostnameVerifier
     * @return 配置完成的 ApiClient
     */
    public ApiClient create(String apiServerUrl, String token, boolean verifySsl) {
        ApiClient client = new ApiClient();
        client.setBasePath(apiServerUrl);
        client.setApiKey(token);
        client.setApiKeyPrefix(KubernetesClusterCredentialConstants.BEARER_PREFIX);
        client.setVerifyingSsl(verifySsl);
        client.setConnectTimeout(properties.getConnectTimeoutMs());
        client.setReadTimeout(properties.getReadTimeoutMs());
        client.setUserAgent(properties.getUserAgent());
        return client;
    }
}
