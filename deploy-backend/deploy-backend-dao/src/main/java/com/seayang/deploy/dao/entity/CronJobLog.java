package com.seayang.deploy.dao.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 定时任务执行日志表实体
 * <p>
 * job_name / bean_name / method_name / method_params 为任务定义的快照：即使任务随后被修改或删除，
 * 历史日志仍可追溯。instance_ip 记录执行该任务的实例 IP，用于停止任务时定位实例。
 */
@Data
@TableName("cron_job_log")
public class CronJobLog implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 关联 cron_job.id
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
     * 执行状态：running / succeeded / failed，见 CronJobConstants
     */
    private String status;

    /**
     * 结果信息：失败异常堆栈 / 停止原因等
     */
    private String message;

    /**
     * 执行实例 IP，用于多实例部署下跨实例路由"停止任务"请求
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
     * 执行耗时（毫秒），执行中为 null
     */
    private Long costMs;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 逻辑删除标识（0-未删除，1-已删除）
     */
    @TableLogic
    private Integer deleted;
}
