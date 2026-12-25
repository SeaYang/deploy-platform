package com.seayang.deploy.facade.request;

import lombok.Data;

import java.io.Serializable;

/**
 * 应用-K8s 集群关联新增入参
 * <p>
 * 部署规格五个字段全部必填、无默认值（决策 R8）。
 */
@Data
public class AppKubernetesClusterCreateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 应用名（必填，引用 app.app_name）
     */
    private String appName;

    /**
     * 集群编码（必填，引用 cluster.code，必须为 kubernetes 类型）
     */
    private String clusterCode;

    /**
     * CPU 请求（必填，K8s Quantity 格式，如 500m、2）
     */
    private String requestsCpu;

    /**
     * 内存请求（必填，K8s Quantity 格式，如 512Mi）
     */
    private String requestsMemory;

    /**
     * CPU 上限（必填，K8s Quantity 格式，如 2、1000m）
     */
    private String limitsCpu;

    /**
     * 内存上限（必填，K8s Quantity 格式，如 2Gi）
     */
    private String limitsMemory;

    /**
     * 副本数（必填，≥ 0）
     */
    private Integer replicas;
}
