package com.seayang.deploy.facade.request;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 集群列表查询条件（分页 GET + query 对象绑定）
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ClusterQueryRequest extends PageQuery {

    /**
     * 集群编码（模糊匹配，可为空）
     */
    private String code;

    /**
     * 集群类型（精确匹配，可为空）：kubernetes / vm / bare_metal
     */
    private String type;

    /**
     * 环境（精确匹配，可为空）：test / prod
     */
    private String env;
}
