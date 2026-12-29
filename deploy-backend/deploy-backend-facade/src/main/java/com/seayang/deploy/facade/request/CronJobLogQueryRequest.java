package com.seayang.deploy.facade.request;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 定时任务执行日志查询条件（分页 GET + query 对象绑定）
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CronJobLogQueryRequest extends PageQuery {

    /**
     * 关联的定时任务 ID（精确匹配，可为空）
     */
    private Long jobId;

    /**
     * 执行状态（精确匹配，可为空）：running / succeeded / failed
     */
    private String status;
}
