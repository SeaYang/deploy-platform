package com.seayang.deploy.dao.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * K8s 集群访问凭证实体
 * <p>
 * 一个 K8s 集群最多一条记录（cluster_code 唯一索引 uk_cluster_code），保存 API Server 地址与
 * ServiceAccount Token，作为执行器访问集群 API 的唯一数据来源。
 * token 明文落库（本期不做加密，见设计文档第 9 章扩展点），接口永不回显明文，只返回末 4 位脱敏值。
 * 凭证与集群同生命周期，本期无删除业务，deleted 恒为 0。
 */
@Data
@TableName("kubernetes_cluster_credential")
public class KubernetesClusterCredential implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 集群编码，引用 cluster.code（必须为 kubernetes 类型）
     */
    private String clusterCode;

    /**
     * API Server 地址，如 https://192.168.10.130:6443（末尾 / 入库前去掉）
     */
    private String apiServerUrl;

    /**
     * ServiceAccount Token（不含 Bearer 前缀）
     */
    private String token;

    /**
     * 是否校验 API Server 证书：1 校验，0 不校验（自签名证书集群用）
     */
    private Integer verifySsl;

    /**
     * 最近一次保存时探测到的 gitVersion，如 v1.23.3（纯展示用）
     */
    private String serverVersion;

    /**
     * 最近一次保存时探测成功的时间
     */
    private Date lastCheckTime;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;

    /**
     * 逻辑删除标识（0-未删除，1-已删除）；本期恒为 0，仅与其他表结构统一
     */
    @TableLogic
    private Integer deleted;
}
