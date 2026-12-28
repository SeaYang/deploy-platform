package com.seayang.deploy.service.service.impl;

import com.seayang.deploy.common.constants.KubernetesClusterCredentialConstants;
import com.seayang.deploy.common.enums.ClusterTypeEnum;
import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.common.util.ValidationUtil;
import com.seayang.deploy.dao.entity.Cluster;
import com.seayang.deploy.dao.entity.KubernetesClusterCredential;
import com.seayang.deploy.dao.entity.KubernetesClusterCredentialDetail;
import com.seayang.deploy.dao.repository.ClusterRepository;
import com.seayang.deploy.dao.repository.KubernetesClusterCredentialRepository;
import com.seayang.deploy.facade.request.KubernetesClusterCredentialSaveRequest;
import com.seayang.deploy.facade.request.KubernetesClusterCredentialTestRequest;
import com.seayang.deploy.facade.response.KubernetesConnectionTestResponse;
import com.seayang.deploy.facade.response.KubernetesClusterCredentialResponse;
import com.seayang.deploy.service.k8s.KubernetesConnectionTester;
import com.seayang.deploy.service.service.KubernetesClusterCredentialService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;

/**
 * K8s 集群访问凭证服务实现
 * <p>
 * 关键约束：
 * <ul>
 *   <li>K1：clusterCode 引用的集群必须存在、未删除且 type = kubernetes</li>
 *   <li>K2：api_server_url 必填、http(s):// 开头、≤ 500；入库前 trim 并去末尾所有 /</li>
 *   <li>K3：token 入库前 trim 并去 Bearer 前缀（大小写不敏感）；新增必填，修改可空（沿用旧值）</li>
 *   <li>K4：保存前必须探测成功，探测参数 = 即将落库的参数</li>
 *   <li>K5：一个集群最多一条凭证，uk_cluster_code 唯一索引兜底</li>
 *   <li>K6：所有响应不含 token 明文</li>
 *   <li>K7：server_version / last_check_time 只在保存时探测成功才写入；测试接口不写库</li>
 *   <li>K10：测试接口 clusterCode 与 apiServerUrl 至少一个非空</li>
 * </ul>
 * 探测在事务外执行：Spring 事务一开始就从数据源取走连接，探测最长要等 connect + read 两段超时，
 * 放进事务会把这条连接占住这么久。因此 save 方法不加 @Transactional，写库经 TransactionTemplate 包裹。
 * <p>
 * 安全约束：所有日志只打 clusterCode / apiServerUrl / 阶段，<b>严禁打印请求对象或 token</b>。
 */
@Slf4j
@Service
public class KubernetesClusterCredentialServiceImpl implements KubernetesClusterCredentialService {

    /** 匹配 Bearer 前缀（大小写不敏感），用于剥离用户从 kubeconfig 误带的前缀 */
    private static final Pattern BEARER_PREFIX_PATTERN = Pattern.compile("^Bearer\\s+", Pattern.CASE_INSENSITIVE);

    private static final Pattern HTTP_PREFIX_PATTERN = Pattern.compile("^https?://", Pattern.CASE_INSENSITIVE);

    @Autowired
    private KubernetesClusterCredentialRepository credentialRepository;

    @Autowired
    private ClusterRepository clusterRepository;

    @Autowired
    private KubernetesConnectionTester connectionTester;

    @Autowired
    private TransactionOperations transactionOps;

    @Override
    public List<KubernetesClusterCredentialResponse> list() {
        return credentialRepository.listDetail().stream().map(this::toResponse).toList();
    }

    @Override
    public KubernetesClusterCredentialResponse detail(String clusterCode) {
        String code = ValidationUtil.checkBusinessKey(clusterCode,
                KubernetesClusterCredentialConstants.MSG_CLUSTER_CODE_REQUIRED,
                KubernetesClusterCredentialConstants.MSG_CLUSTER_CODE_TOO_LONG);
        // 未配置时 LEFT JOIN 结果 configured=false 而非 null；只有集群不存在 / 非 K8s 才为 null
        KubernetesClusterCredentialDetail detail = credentialRepository.selectDetailByClusterCode(code);
        if (detail == null) {
            throw new BusinessException(String.format(
                    KubernetesClusterCredentialConstants.MSG_CLUSTER_NOT_EXIST, code));
        }
        return toResponse(detail);
    }

    @Override
    public KubernetesConnectionTestResponse test(KubernetesClusterCredentialTestRequest request) {
        if (request == null) {
            throw new BusinessException(KubernetesClusterCredentialConstants.MSG_TEST_PARAMS_REQUIRED);
        }
        String clusterCode = ValidationUtil.normalizeNullable(request.getClusterCode());
        String apiServerUrl = ValidationUtil.normalizeNullable(request.getApiServerUrl());
        String token = ValidationUtil.normalizeNullable(request.getToken());

        // K10：clusterCode 与 apiServerUrl 至少一个非空
        if (clusterCode == null && apiServerUrl == null) {
            throw new BusinessException(KubernetesClusterCredentialConstants.MSG_TEST_PARAMS_REQUIRED);
        }
        KubernetesClusterCredential existing = null;
        if (clusterCode != null) {
            // 行级测试（只传 clusterCode）时，库中必须有凭证才能测；只改地址的编辑态也按 clusterCode 取旧 token
            existing = credentialRepository.selectByClusterCode(clusterCode);
            if (existing == null && (apiServerUrl == null || token == null)) {
                throw new BusinessException(String.format(
                        KubernetesClusterCredentialConstants.MSG_CREDENTIAL_NOT_CONFIGURED, clusterCode));
            }
        }
        if (token == null && existing == null) {
            // clusterCode 为空且 token 也为空，无法确定要测试的 token
            throw new BusinessException(KubernetesClusterCredentialConstants.MSG_TEST_TOKEN_REQUIRED);
        }

        String url = normalizeApiServerUrl(apiServerUrl != null ? apiServerUrl : existing.getApiServerUrl());
        String effectiveToken = normalizeToken(token != null ? token : existing.getToken());
        boolean verifySsl = request.getVerifySsl() != null
                ? request.getVerifySsl()
                : (existing == null || isVerifySsl(existing.getVerifySsl()));

        // 只探测、不写库（K7）
        return connectionTester.test(url, effectiveToken, verifySsl);
    }

    @Override
    public KubernetesClusterCredentialResponse save(KubernetesClusterCredentialSaveRequest request) {
        if (request == null) {
            throw new BusinessException(KubernetesClusterCredentialConstants.MSG_CLUSTER_CODE_REQUIRED);
        }
        String clusterCode = ValidationUtil.checkBusinessKey(request.getClusterCode(),
                KubernetesClusterCredentialConstants.MSG_CLUSTER_CODE_REQUIRED,
                KubernetesClusterCredentialConstants.MSG_CLUSTER_CODE_TOO_LONG);

        // K1：集群存在、未删除且 type = kubernetes
        Cluster cluster = clusterRepository.selectByCode(clusterCode);
        if (cluster == null) {
            throw new BusinessException(String.format(
                    KubernetesClusterCredentialConstants.MSG_CLUSTER_NOT_EXIST, clusterCode));
        }
        if (!ClusterTypeEnum.KUBERNETES.getCode().equals(cluster.getType())) {
            throw new BusinessException(String.format(
                    KubernetesClusterCredentialConstants.MSG_CLUSTER_NOT_KUBERNETES, clusterCode, cluster.getType()));
        }

        // K2 / K3：规范化
        String apiServerUrl = normalizeApiServerUrl(request.getApiServerUrl());
        String requestToken = normalizeToken(request.getToken());
        boolean verifySsl = request.getVerifySsl() != null && request.getVerifySsl();

        // K3：token 为空表示沿用旧值；旧值也没有则报错
        KubernetesClusterCredential existing = credentialRepository.selectByClusterCode(clusterCode);
        String effectiveToken = requestToken;
        if (effectiveToken == null) {
            if (existing == null) {
                throw new BusinessException(KubernetesClusterCredentialConstants.MSG_TOKEN_REQUIRED);
            }
            effectiveToken = existing.getToken();
        }

        // K4：保存前强制探测，失败拒绝落库；探测参数 = 即将落库的参数
        KubernetesConnectionTestResponse probe = connectionTester.test(apiServerUrl, effectiveToken, verifySsl);
        if (!Boolean.TRUE.equals(probe.getSuccess())) {
            log.warn("保存 K8s 凭证前探测失败, clusterCode={}, url={}, stage={}",
                    clusterCode, apiServerUrl, probe.getStage());
            throw new BusinessException(String.format(
                    KubernetesClusterCredentialConstants.MSG_SAVE_TEST_FAILED, probe.getMessage()));
        }

        Date now = new Date();
        final String tokenToPersist = effectiveToken;
        try {
            transactionOps.executeWithoutResult(status -> upsert(clusterCode, apiServerUrl, tokenToPersist,
                    verifySsl, probe.getServerVersion(), now, existing));
        } catch (DuplicateKeyException e) {
            // K5：并发下两次保存同一集群，唯一索引让第二条失败，转为友好提示
            throw new BusinessException(KubernetesClusterCredentialConstants.MSG_CREDENTIAL_DUPLICATED);
        }

        log.info("保存 K8s 凭证成功, clusterCode={}, url={}, serverVersion={}, created={}",
                clusterCode, apiServerUrl, probe.getServerVersion(), existing == null);

        KubernetesClusterCredentialDetail detail = credentialRepository.selectDetailByClusterCode(clusterCode);
        return toResponse(detail);
    }

    /**
     * 插入或更新（在 TransactionTemplate 事务内执行）
     */
    private void upsert(String clusterCode, String apiServerUrl, String token, boolean verifySsl,
                        String serverVersion, Date lastCheckTime, KubernetesClusterCredential existing) {
        if (existing == null) {
            KubernetesClusterCredential entity = new KubernetesClusterCredential();
            entity.setClusterCode(clusterCode);
            entity.setApiServerUrl(apiServerUrl);
            entity.setToken(token);
            entity.setVerifySsl(verifySsl ? 1 : 0);
            entity.setServerVersion(serverVersion);
            entity.setLastCheckTime(lastCheckTime);
            credentialRepository.insert(entity);
            return;
        }
        KubernetesClusterCredential update = new KubernetesClusterCredential();
        update.setId(existing.getId());
        update.setApiServerUrl(apiServerUrl);
        update.setToken(token);
        update.setVerifySsl(verifySsl ? 1 : 0);
        update.setServerVersion(serverVersion);
        update.setLastCheckTime(lastCheckTime);
        credentialRepository.updateById(update);
    }

    // ===== 规范化 =====

    /** K2：必填、http(s):// 开头、≤ 500；trim 并去掉末尾所有 / */
    static String normalizeApiServerUrl(String raw) {
        String url = ValidationUtil.requireText(raw, KubernetesClusterCredentialConstants.MSG_API_SERVER_URL_REQUIRED);
        url = url.replaceAll("/+$", "");
        if (!HTTP_PREFIX_PATTERN.matcher(url).find()) {
            throw new BusinessException(KubernetesClusterCredentialConstants.MSG_API_SERVER_URL_INVALID);
        }
        ValidationUtil.checkMaxLength(url, KubernetesClusterCredentialConstants.MAX_API_SERVER_URL_LENGTH,
                KubernetesClusterCredentialConstants.MSG_API_SERVER_URL_TOO_LONG);
        return url;
    }

    /** K3：trim、去 Bearer 前缀（大小写不敏感）；空串转 null 表示"未填写" */
    static String normalizeToken(String raw) {
        String token = ValidationUtil.normalizeNullable(raw);
        if (token == null) {
            return null;
        }
        return BEARER_PREFIX_PATTERN.matcher(token).replaceFirst("");
    }

    private static boolean isVerifySsl(Integer verifySsl) {
        return verifySsl == null || verifySsl != 0;
    }

    // ===== 响应转换 =====

    private KubernetesClusterCredentialResponse toResponse(KubernetesClusterCredentialDetail detail) {
        if (detail == null) {
            return null;
        }
        KubernetesClusterCredentialResponse response = new KubernetesClusterCredentialResponse();
        // BeanUtils 复制同名属性：clusterCode / clusterEnv / apiServerUrl / tokenMasked / serverVersion / lastCheckTime / updateTime
        BeanUtils.copyProperties(detail, response);
        response.setConfigured(Boolean.TRUE.equals(detail.getConfigured()));
        response.setTokenConfigured(Boolean.TRUE.equals(detail.getTokenConfigured()));
        response.setVerifySsl(detail.getVerifySsl() == null ? Boolean.TRUE : detail.getVerifySsl());
        return response;
    }
}
