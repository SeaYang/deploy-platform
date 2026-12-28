package com.seayang.deploy.facade.request;

import lombok.Data;

import java.io.Serializable;

/**
 * K8s 连接测试入参（只探测、不写库）
 * <p>
 * 三种典型组合：① 新增态 clusterCode + apiServerUrl + token；② 编辑态只改地址 clusterCode + apiServerUrl，
 * token 留空；③ 行级测试只传 clusterCode，地址 / token 都留空，按库中已保存凭证探测（决策 K10）。
 */
@Data
public class KubernetesClusterCredentialTestRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 集群编码（可选）；传了则允许 apiServerUrl / token 留空，留空的从库中该集群的已保存凭证取
     */
    private String clusterCode;

    /**
     * 本次要测试的地址（与 clusterCode 至少一个非空）
     */
    private String apiServerUrl;

    /**
     * 本次要测试的 token；为空时按 clusterCode 取库中旧值，两者都没有则报错
     */
    private String token;

    /**
     * 是否校验证书（必填）；行级测试时前端传库中值
     */
    private Boolean verifySsl;
}
