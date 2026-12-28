package com.seayang.deploy.service.k8s;

import com.seayang.deploy.common.constants.KubernetesClusterCredentialConstants;
import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.common.exception.KubernetesClientException;
import com.seayang.deploy.dao.entity.KubernetesClusterCredential;
import com.seayang.deploy.dao.repository.KubernetesClusterCredentialRepository;
import io.kubernetes.client.openapi.ApiClient;
import io.kubernetes.client.openapi.ApiException;
import io.kubernetes.client.openapi.apis.VersionApi;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * K8s 客户端门面：按集群编码懒加载并缓存 ApiClient（决策 C8）
 * <p>
 * 凭证在库里、集群有多个，不能在启动时注册固定 ApiClient Bean；首次访问某集群时按库中凭证构建并缓存，
 * 之后复用同一个连接池。缓存随进程生命周期存在，凭证变更后需重启服务才会用新凭证重建
 * （平台多实例部署，进程内失效只对当前实例生效，不做进程内缓存失效）。
 * <p>
 * 并发：{@code ConcurrentHashMap.computeIfAbsent} 对同一 key 的构建是原子的，多线程同时首次访问同一集群只构建一次，
 * 不需要额外加锁。映射函数内只做"查库 → factory.create"，不再操作同一个 map（否则死锁 / IllegalStateException）。
 * 凭证不存在时抛 {@link BusinessException} 而非返回 null：异常从 computeIfAbsent 原样抛出，map 不留痕迹。
 */
@Slf4j
@Component
public class KubernetesClient {

    /** clusterCode → ApiClient，懒加载 */
    private final ConcurrentHashMap<String, ApiClient> clients = new ConcurrentHashMap<>();

    @Autowired
    private KubernetesClientFactory factory;

    @Autowired
    private KubernetesClusterCredentialRepository credentialRepository;

    /**
     * 取或建：缓存命中直接返回；未命中则查库取凭证 → factory.create → 放入缓存
     *
     * @throws BusinessException 集群尚未配置凭证
     */
    public ApiClient getApiClient(String clusterCode) {
        return clients.computeIfAbsent(clusterCode, this::build);
    }

    /**
     * 便捷方法：查询集群版本（执行器路径，失败抛 {@link KubernetesClientException}）
     */
    public String getServerVersion(String clusterCode) {
        ApiClient apiClient = getApiClient(clusterCode);
        try {
            return new VersionApi(apiClient).getCode().getGitVersion();
        } catch (ApiException e) {
            // 只记 URL 与 HTTP 状态，不记 token
            log.warn("查询 K8s 版本失败, clusterCode={}, url={}, httpStatus={}",
                    clusterCode, apiClient.getBasePath(), e.getCode());
            throw new KubernetesClientException(KubernetesErrorTranslator.versionStage(e),
                    String.format(KubernetesClusterCredentialConstants.MSG_SERVER_ERROR, e.getCode()), e);
        } catch (RuntimeException e) {
            // client-java 底层 OkHttp 的网络异常（连接拒绝 / 超时 / TLS）均以 RuntimeException 包装抛出
            log.warn("查询 K8s 版本失败（网络异常）, clusterCode={}, url={}, error={}",
                    clusterCode, apiClient.getBasePath(), e.toString());
            throw new KubernetesClientException(KubernetesClusterCredentialConstants.STAGE_CONNECT,
                    KubernetesErrorTranslator.versionMessage(e), e);
        }
    }

    /**
     * 查库取凭证并构建 ApiClient；凭证不存在抛 BusinessException，computeIfAbsent 原样抛出且不留缓存
     */
    private ApiClient build(String clusterCode) {
        KubernetesClusterCredential credential = credentialRepository.selectByClusterCode(clusterCode);
        if (credential == null) {
            throw new BusinessException(String.format(
                    KubernetesClusterCredentialConstants.MSG_CREDENTIAL_NOT_CONFIGURED, clusterCode));
        }
        log.info("构建 K8s ApiClient, clusterCode={}, url={}, verifySsl={}",
                clusterCode, credential.getApiServerUrl(), credential.getVerifySsl());
        return factory.create(credential.getApiServerUrl(), credential.getToken(),
                isVerifySsl(credential.getVerifySsl()));
    }

    private static boolean isVerifySsl(Integer verifySsl) {
        return verifySsl == null || verifySsl != 0;
    }
}
