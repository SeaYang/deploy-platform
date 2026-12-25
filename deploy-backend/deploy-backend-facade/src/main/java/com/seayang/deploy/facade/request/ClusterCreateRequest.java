package com.seayang.deploy.facade.request;

import lombok.Data;

import java.io.Serializable;

/**
 * 集群新增入参
 * <p>
 * 集群只提供新增、查询（决策 D7），不提供修改与删除接口，因此没有 UpdateRequest。
 */
@Data
public class ClusterCreateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 集群编码（必填，业务键，创建后不可变，长度 ≤ 200）。
     * 推荐格式 {type}-{region}[-{az}]-{env}-{seq}，如 k8s-hz-a-prod-01，但平台不做格式校验
     */
    private String code;

    /**
     * 集群类型（必填）：kubernetes / vm / bare_metal，见 ClusterTypeEnum
     */
    private String type;

    /**
     * 环境（必填）：test / prod，见 EnvEnum
     */
    private String env;
}
