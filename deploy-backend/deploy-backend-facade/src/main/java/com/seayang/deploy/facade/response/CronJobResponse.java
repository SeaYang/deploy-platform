package com.seayang.deploy.facade.response;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 定时任务响应
 */
@Data
public class CronJobResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 任务 ID
     */
    private Long id;

    /**
     * 任务名称
     */
    private String name;

    /**
     * 目标 Spring Bean 名称
     */
    private String beanName;

    /**
     * 目标方法名称
     */
    private String methodName;

    /**
     * 方法参数，JSON 数组字符串，无参为 null
     */
    private String methodParams;

    /**
     * CRON 表达式（6 位：秒 分 时 日 月 周）
     */
    private String cronExpr;

    /**
     * 是否启用：0-停用 1-启用
     */
    private Integer enabled;

    /**
     * 错过执行策略：fire_now / fire_once / skip
     */
    private String misfirePolicy;

    /**
     * 是否允许并发执行：0-禁止 1-允许
     */
    private Integer concurrent;

    /**
     * 下一次触发时间（停用后为 null）
     */
    private Date nextFireTime;

    /**
     * 上一次触发时间
     */
    private Date lastFireTime;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;
}
