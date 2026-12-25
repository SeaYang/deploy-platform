package com.seayang.deploy.dao.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 集群基本信息实体
 * <p>
 * 发布的落地目标，以 code 作为业务键被 app_kubernetes_cluster 与发布单引用。
 * 一个集群只属于一个环境（决策 D2，集群级环境隔离），环境由 cluster.env 派生。
 * 本期只提供新增、查询（决策 D7），不提供修改与删除。
 */
@Data
@TableName("cluster")
public class Cluster implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 集群编码，业务键，不可变
     */
    private String code;

    /**
     * 集群类型：kubernetes / vm / bare_metal，见 ClusterTypeEnum
     */
    private String type;

    /**
     * 环境：test / prod，见 EnvEnum
     */
    private String env;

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
