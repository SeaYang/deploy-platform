package com.seayang.deploy.dao.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 定时任务定义表实体
 * <p>
 * 任务定义与调度状态合并存放在同一张表：next_fire_time / last_fire_time / revision 直接放在 cron_job 表中，
 * 不需要额外的调度表。多实例部署下通过 revision 乐观锁（CAS）抢占同一次触发。
 */
@Data
@TableName("cron_job")
public class CronJob implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(type = IdType.AUTO)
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
     * 方法参数，JSON 数组字符串，如 ["daily", 500]，无参为 null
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
     * 错过执行策略，见 MisfirePolicyEnum
     */
    private String misfirePolicy;

    /**
     * 是否允许并发执行：0-禁止并发 1-允许并发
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
     * 乐观锁版本号，用于多实例抢占调度
     */
    private Integer revision;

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
