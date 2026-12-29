package com.seayang.deploy.facade.response;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 定时任务执行日志响应
 */
@Data
public class CronJobLogResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 日志 ID
     */
    private Long id;

    /**
     * 关联的定时任务 ID
     */
    private Long jobId;

    /**
     * 任务名称快照
     */
    private String jobName;

    /**
     * Bean 名称快照
     */
    private String beanName;

    /**
     * 方法名称快照
     */
    private String methodName;

    /**
     * 方法参数快照
     */
    private String methodParams;

    /**
     * 执行状态：running / succeeded / failed
     */
    private String status;

    /**
     * 结果信息：失败异常堆栈 / 停止原因等
     */
    private String message;

    /**
     * 执行实例 IP
     */
    private String instanceIp;

    /**
     * 开始时间
     */
    private Date startTime;

    /**
     * 结束时间，执行中为 null
     */
    private Date endTime;

    /**
     * 执行耗时（毫秒）
     */
    private Long costMs;

    /**
     * 创建时间
     */
    private Date createTime;
}
