package com.seayang.deploy.facade.request;

import lombok.Data;

import java.io.Serializable;

/**
 * 分页查询基类（页码从 1 开始）
 */
@Data
public class PageQuery implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 页码（从 1 开始）
     */
    private Integer pageNum = 1;

    /**
     * 每页条数
     */
    private Integer pageSize = 10;
}
