package com.seayang.deploy.facade.request;

import lombok.Data;

import java.io.Serializable;

/**
 * 定时任务修改入参（启用状态不在此修改，走 enable / disable 接口）
 */
@Data
public class CronJobUpdateRequest implements Serializable {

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
     * 方法参数，JSON 数组字符串；无参传 null 或空字符串
     */
    private String methodParams;

    /**
     * CRON 表达式（6 位：秒 分 时 日 月 周）
     */
    private String cronExpr;

    /**
     * 错过执行策略，见 MisfirePolicyEnum
     */
    private String misfirePolicy;

    /**
     * 是否允许并发执行：0-禁止 1-允许
     */
    private Integer concurrent;
}
