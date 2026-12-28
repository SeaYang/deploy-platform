package com.seayang.deploy.facade.request;

import lombok.Data;

import java.io.Serializable;

/**
 * K8s 集群访问凭证保存入参（Upsert：新增与修改共用）
 * <p>
 * 服务端保存前强制探测连接，失败拒绝落库（决策 K4 / C6）。
 */
@Data
public class KubernetesClusterCredentialSaveRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 集群编码（必填，必须是 type = kubernetes 且未删除的集群）
     */
    private String clusterCode;

    /**
     * API Server 地址（必填，http(s):// 开头，≤ 500；末尾 / 入库前去掉）
     */
    private String apiServerUrl;

    /**
     * ServiceAccount Token（不含 Bearer 前缀）；新增时必填，修改时为空表示沿用旧 token
     */
    private String token;

    /**
     * 是否校验证书（必填）
     */
    private Boolean verifySsl;
}
