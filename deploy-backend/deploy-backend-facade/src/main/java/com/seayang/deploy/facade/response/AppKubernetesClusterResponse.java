package com.seayang.deploy.facade.response;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 应用-K8s 集群关联响应
 * <p>
 * 除部署规格外，附带所属集群的 env / type，环境由集群派生（决策 D2，关联表不存 env）。
 */
@Data
public class AppKubernetesClusterResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    private Long id;

    /**
     * 应用名
     */
    private String appName;

    /**
     * 集群编码
     */
    private String clusterCode;

    /**
     * CPU 请求（K8s Quantity 原文）
     */
    private String requestsCpu;

    /**
     * 内存请求（K8s Quantity 原文）
     */
    private String requestsMemory;

    /**
     * CPU 上限（K8s Quantity 原文）
     */
    private String limitsCpu;

    /**
     * 内存上限（K8s Quantity 原文）
     */
    private String limitsMemory;

    /**
     * 副本数
     */
    private Integer replicas;

    /**
     * 所属集群类型（派生自 cluster.type）
     */
    private String clusterType;

    /**
     * 所属集群环境（派生自 cluster.env）
     */
    private String clusterEnv;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;
}
