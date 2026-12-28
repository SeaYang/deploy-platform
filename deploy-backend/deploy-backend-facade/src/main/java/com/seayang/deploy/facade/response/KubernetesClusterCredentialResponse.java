package com.seayang.deploy.facade.response;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * K8s 集群访问凭证响应
 * <p>
 * 安全约束（决策 K6）：本类<b>没有 token 字段</b>，只返回 tokenMasked（**** + 末 4 位）。
 * 未配置凭证的集群 configured = false，凭证字段均为 null。
 */
@Data
public class KubernetesClusterCredentialResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 集群编码
     */
    private String clusterCode;

    /**
     * 集群环境（来自 cluster.env）
     */
    private String clusterEnv;

    /**
     * 是否已配置凭证
     */
    private Boolean configured;

    /**
     * API Server 地址，未配置为 null
     */
    private String apiServerUrl;

    /**
     * 脱敏后的 token：仅保留末 4 位，前缀 ****，如 ****9fAb；未配置为 null
     */
    private String tokenMasked;

    /**
     * 是否已设置 token（与 configured 恒等，为前端语义清晰而保留）
     */
    private Boolean tokenConfigured;

    /**
     * 是否校验证书
     */
    private Boolean verifySsl;

    /**
     * 最近一次保存时探测成功拿到的版本
     */
    private String serverVersion;

    /**
     * 最近一次保存时探测成功的时间
     */
    private Date lastCheckTime;

    /**
     * 凭证最后修改时间
     */
    private Date updateTime;
}
