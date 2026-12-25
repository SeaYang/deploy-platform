package com.seayang.deploy.dao.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 应用-K8s 集群关联实体
 * <p>
 * 应用与集群 M:N 关系的连接点，一行表示"某应用部署在某 K8s 集群上，规格为 X"。
 * 部署规格五个字段全部必填、无默认值（决策 R8）；Quantity 原样存储 K8s 字符串（决策 D6）。
 * 解除关联为逻辑删除，解绑后同一 (app_name, cluster_code) 可重新绑定（决策 R5）。
 */
@Data
@TableName("app_kubernetes_cluster")
public class AppKubernetesCluster implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 应用名，引用 app.app_name
     */
    private String appName;

    /**
     * 集群编码，引用 cluster.code（必须为 kubernetes 类型）
     */
    private String clusterCode;

    /**
     * CPU 请求，K8s Quantity 格式，如 500m、2
     */
    private String requestsCpu;

    /**
     * 内存请求，K8s Quantity 格式，如 512Mi
     */
    private String requestsMemory;

    /**
     * CPU 上限，K8s Quantity 格式，如 2、1000m
     */
    private String limitsCpu;

    /**
     * 内存上限，K8s Quantity 格式，如 2Gi
     */
    private String limitsMemory;

    /**
     * 副本数
     */
    private Integer replicas;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;

    /**
     * 逻辑删除标识（0-未删除，1-已删除）
     */
    @TableLogic
    private Integer deleted;
}
