package com.seayang.deploy.dao.entity;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * K8s 集群凭证列表行实体（非表映射）
 * <p>
 * 以 cluster 为主表 LEFT JOIN kubernetes_cluster_credential 派生（决策 K11）：
 * 未配置凭证的 K8s 集群也出现在列表里，此时凭证字段（apiServerUrl / serverVersion / lastCheckTime 等）均为 null。
 * 为避免把 token 带到 Service 之外，本类<b>不映射 token 列</b>，脱敏由 XML 查询直接完成。
 */
@Data
public class KubernetesClusterCredentialDetail implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 凭证主键，未配置为 null
     */
    private Long id;

    /**
     * 集群编码（cluster.code）
     */
    private String clusterCode;

    /**
     * 集群环境（cluster.env）
     */
    private String clusterEnv;

    /**
     * 是否已配置凭证：JOIN 到凭证行即 true
     */
    private Boolean configured;

    /**
     * API Server 地址，未配置为 null
     */
    private String apiServerUrl;

    /**
     * 脱敏后的 token（**** + 末 4 位），未配置为 null。查询层直接 SUBSTRING 完成，明文不出 DAO
     */
    private String tokenMasked;

    /**
     * 是否已设置 token（token 列非空，与 configured 恒等；为前端语义清晰而保留）
     */
    private Boolean tokenConfigured;

    /**
     * 是否校验证书，未配置为 null
     */
    private Boolean verifySsl;

    /**
     * 最近一次保存时探测成功拿到的版本，未配置为 null
     */
    private String serverVersion;

    /**
     * 最近一次保存时探测成功的时间，未配置为 null
     */
    private Date lastCheckTime;

    /**
     * 凭证最后修改时间，未配置为 null
     */
    private Date updateTime;
}
