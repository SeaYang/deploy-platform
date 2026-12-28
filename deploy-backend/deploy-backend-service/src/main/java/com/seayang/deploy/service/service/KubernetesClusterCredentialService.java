package com.seayang.deploy.service.service;

import com.seayang.deploy.facade.request.KubernetesClusterCredentialSaveRequest;
import com.seayang.deploy.facade.request.KubernetesClusterCredentialTestRequest;
import com.seayang.deploy.facade.response.KubernetesConnectionTestResponse;
import com.seayang.deploy.facade.response.KubernetesClusterCredentialResponse;

import java.util.List;

/**
 * K8s 集群访问凭证服务（配置连接：Upsert + 连接测试，设计文档 4.6 规则 K1 ~ K11）
 */
public interface KubernetesClusterCredentialService {

    /**
     * 凭证列表：所有 K8s 集群（含未配置），token 脱敏
     */
    List<KubernetesClusterCredentialResponse> list();

    /**
     * 单个集群的凭证详情；未配置时 configured = false，不抛"不存在"
     */
    KubernetesClusterCredentialResponse detail(String clusterCode);

    /**
     * 测试连接：只探测、不写库；地址 / token 留空时按 clusterCode 取库中旧值
     */
    KubernetesConnectionTestResponse test(KubernetesClusterCredentialTestRequest request);

    /**
     * 保存（Upsert）：校验集群 → 规范化 → 探测（失败拒绝落库）→ 插入 / 更新 → 清客户端缓存；token 为空表示沿用旧值
     */
    KubernetesClusterCredentialResponse save(KubernetesClusterCredentialSaveRequest request);
}
