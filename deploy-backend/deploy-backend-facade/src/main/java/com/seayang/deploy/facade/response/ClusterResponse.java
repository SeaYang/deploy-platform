package com.seayang.deploy.facade.response;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 集群信息响应
 */
@Data
public class ClusterResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    private Long id;

    /**
     * 集群编码（业务键）
     */
    private String code;

    /**
     * 集群类型：kubernetes / vm / bare_metal
     */
    private String type;

    /**
     * 环境：test / prod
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
}
