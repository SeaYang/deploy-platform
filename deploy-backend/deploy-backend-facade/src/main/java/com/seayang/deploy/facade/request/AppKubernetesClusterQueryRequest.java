package com.seayang.deploy.facade.request;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 应用-K8s 集群关联列表查询条件（分页 GET + query 对象绑定）
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AppKubernetesClusterQueryRequest extends PageQuery {

    /**
     * 应用名（精确匹配，可为空）
     */
    private String appName;

    /**
     * 集群编码（精确匹配，可为空）
     */
    private String clusterCode;

    /**
     * 集群环境（精确匹配，可为空）：test / prod。按关联集群的 env 过滤（R6：JOIN 的 cluster 需未删除）
     */
    private String env;

    /**
     * 集群类型（精确匹配，可为空）：关联的 cluster 始终为 kubernetes，预留以便扩展
     */
    private String type;
}
