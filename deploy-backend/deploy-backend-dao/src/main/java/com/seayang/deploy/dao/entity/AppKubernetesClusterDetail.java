package com.seayang.deploy.dao.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 应用-K8s 集群关联详情实体（非表映射）
 * <p>
 * 由 app_kubernetes_cluster JOIN cluster 派生，附带所属集群的 type / env，
 * 用于列表展示与"某应用在生产环境的集群"等按环境过滤场景（决策 D2：环境由集群派生）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AppKubernetesClusterDetail extends AppKubernetesCluster {

    private static final long serialVersionUID = 1L;

    /**
     * 所属集群类型（派生自 cluster.type，关联表只允许 kubernetes）
     */
    private String clusterType;

    /**
     * 所属集群环境（派生自 cluster.env）
     */
    private String clusterEnv;
}
