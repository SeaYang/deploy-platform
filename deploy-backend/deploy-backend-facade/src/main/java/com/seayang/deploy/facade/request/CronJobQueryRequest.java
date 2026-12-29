package com.seayang.deploy.facade.request;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 定时任务列表查询条件（分页 GET + query 对象绑定）
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CronJobQueryRequest extends PageQuery {

    /**
     * 任务名称（模糊匹配，可为空）
     */
    private String name;

    /**
     * 是否启用（精确匹配，可为空）：0-停用 1-启用
     */
    private Integer enabled;
}
