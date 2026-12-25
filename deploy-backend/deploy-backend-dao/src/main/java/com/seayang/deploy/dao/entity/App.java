package com.seayang.deploy.dao.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 应用基本信息实体
 * <p>
 * 应用是发布的基本单元，以 app_name 作为业务键被 app_kubernetes_cluster 与发布单引用。
 * 本期只提供新增、查询（决策 D7），不提供修改与删除；deleted 字段为将来对接上游同步预留。
 */
@Data
@TableName("app")
public class App implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 应用名，业务键，不可变
     */
    private String appName;

    /**
     * 编程语言，首字母大写，填语言本身，如 Java / Go / JavaScript
     */
    private String programmingLanguage;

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
