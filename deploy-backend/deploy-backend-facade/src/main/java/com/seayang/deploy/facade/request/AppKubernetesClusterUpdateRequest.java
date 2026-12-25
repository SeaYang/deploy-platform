package com.seayang.deploy.facade.request;

import lombok.Data;

import java.io.Serializable;

/**
 * 应用-K8s 集群关联修改入参
 * <p>
 * 只允许修改部署规格，app_name / cluster_code 为业务键不可修改（决策 R1）。
 * 修改只影响之后创建的发布单，进行中的发布使用建单时的快照（决策 D8 / R9）。
 */
@Data
public class AppKubernetesClusterUpdateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 关联 id（必填）
     */
    private Long id;

    /**
     * CPU 请求（必填，K8s Quantity 格式）
     */
    private String requestsCpu;

    /**
     * 内存请求（必填，K8s Quantity 格式）
     */
    private String requestsMemory;

    /**
     * CPU 上限（必填，K8s Quantity 格式）
     */
    private String limitsCpu;

    /**
     * 内存上限（必填，K8s Quantity 格式）
     */
    private String limitsMemory;

    /**
     * 副本数（必填，≥ 0）
     */
    private Integer replicas;
}
