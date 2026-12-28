package com.seayang.deploy.service.k8s;

import com.seayang.deploy.common.constants.KubernetesClusterCredentialConstants;
import com.seayang.deploy.facade.response.KubernetesConnectionTestResponse;
import io.kubernetes.client.openapi.ApiClient;
import io.kubernetes.client.openapi.ApiException;
import io.kubernetes.client.openapi.apis.CoreV1Api;
import io.kubernetes.client.openapi.apis.VersionApi;
import io.kubernetes.client.openapi.models.VersionInfo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;


/**
 * K8s 连接探测（两步：GET /version + CoreV1Api.listPodForAllNamespaces(limit=1)，决策 C5）
 * <p>
 * 用<b>表单参数</b>建临时 ApiClient（经 {@link KubernetesClientFactory#create}），不走 {@link KubernetesClient} 的缓存：
 * 缓存里的 ApiClient 绑定的是库中旧凭证，不是用户正在填的。探测用完即丢弃，调用频率极低，不需要缓存。
 * <p>
 * 两步合起来回答"地址对不对、证书通不通、token 有效不有效、权限够不够"：
 * /version 匿名可访问（token 乱填也 200），只能证明地址 / 证书；listPods 需认证，401 = token 无效，403 = RBAC 不足。
 * <p>
 * 第二步选 pods 而非 nodes：发布平台的 CD 身份（rollouts-cd-client）按 RBAC 只持有 pods / pods/log / events /
 * services / deployments / rollouts 等资源的 cluster 级权限，<b>没有</b> nodes 读权限；用 nodes 探测会把合法的
 * CD Token 误判为 FORBIDDEN。pods 是 CD 执行发布必然需要的权限，且与 nodes 同为 cluster-scope、1.x 全版本可用。
 * <p>
 * 探测结果不抛 KubernetesClientException："连不上"是测试的正常结果，用 success=false + stage + message 表达。
 */
@Slf4j
@Component
public class KubernetesConnectionTester {

    @Autowired
    private KubernetesClientFactory factory;

    /**
     * 两步探测
     *
     * @param apiServerUrl API Server 地址
     * @param token        ServiceAccount Token（不含 Bearer 前缀）
     * @param verifySsl    是否校验证书
     * @return 探测结果：成功 success=true / stage=OK；失败 success=false + 阶段 + 可读提示
     */
    public KubernetesConnectionTestResponse test(String apiServerUrl, String token, boolean verifySsl) {
        long start = System.currentTimeMillis();
        ApiClient apiClient = factory.create(apiServerUrl, token, verifySsl);
        String url = apiClient.getBasePath();

        // 第一步：GET /version（匿名接口）
        VersionInfo versionInfo;
        try {
            versionInfo = new VersionApi(apiClient).getCode();
        } catch (ApiException e) {
            log.warn("K8s 连接探测 /version 失败, url={}, httpStatus={}", url, e.getCode());
            return KubernetesConnectionTestResponse.fail(
                    KubernetesErrorTranslator.versionStage(e),
                    KubernetesErrorTranslator.versionMessage(e),
                    null, System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            log.warn("K8s 连接探测 /version 失败（网络 / 证书异常）, url={}, error={}", url, e.toString());
            return KubernetesConnectionTestResponse.fail(
                    KubernetesClusterCredentialConstants.STAGE_CONNECT,
                    KubernetesErrorTranslator.versionMessage(e),
                    null, System.currentTimeMillis() - start);
        }
        String serverVersion = versionInfo == null ? null : versionInfo.getGitVersion();

        // 第二步：listPods(limit=1)（需认证 + pods 读权限，CD 身份必有的权限）
        // 参数顺序：(allowWatchBookmarks, continue, fieldSelector, labelSelector, limit, pretty, resourceVersion, resourceVersionMatch, timeoutSeconds, watch)
        try {
            new CoreV1Api(apiClient).listPodForAllNamespaces(
                    null, null, null, null, 1, null, null, null, null, null);
        } catch (ApiException e) {
            log.warn("K8s 连接探测 listPods 失败, url={}, httpStatus={}", url, e.getCode());
            return KubernetesConnectionTestResponse.fail(
                    KubernetesErrorTranslator.authStage(e),
                    KubernetesErrorTranslator.authMessage(e),
                    serverVersion, System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            log.warn("K8s 连接探测 listPods 失败（网络 / 证书异常）, url={}, error={}", url, e.toString());
            return KubernetesConnectionTestResponse.fail(
                    KubernetesClusterCredentialConstants.STAGE_CONNECT,
                    KubernetesErrorTranslator.authMessage(e),
                    serverVersion, System.currentTimeMillis() - start);
        }

        log.info("K8s 连接探测成功, url={}, serverVersion={}", url, serverVersion);
        return KubernetesConnectionTestResponse.ok(serverVersion, System.currentTimeMillis() - start);
    }
}
