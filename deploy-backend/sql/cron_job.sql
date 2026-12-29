-- 定时任务定义表
CREATE TABLE `cron_job` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `name`            VARCHAR(100) NOT NULL COMMENT '任务名称',
    `bean_name`       VARCHAR(200) NOT NULL COMMENT '目标 Spring Bean 名称，如 deployHealthCheckJob',
    `method_name`     VARCHAR(100) NOT NULL COMMENT '目标方法名称',
    `method_params`   VARCHAR(500) NULL COMMENT '方法参数，JSON 数组字符串，如 ["daily", 500]，无参为 NULL',
    `cron_expr`       VARCHAR(128) NOT NULL COMMENT 'CRON 表达式（6 位：秒 分 时 日 月 周）',
    `enabled`         TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用：0 停用，1 启用',
    `misfire_policy`  VARCHAR(20)  NOT NULL DEFAULT 'fire_now' COMMENT '错过执行策略：fire_now 立即执行 / fire_once 仅补偿一次 / skip 跳过',
    `concurrent`      TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否允许并发执行：0 禁止，1 允许',
    `next_fire_time`  DATETIME     NULL COMMENT '下一次触发时间，停用后为 NULL',
    `last_fire_time`  DATETIME     NULL COMMENT '上一次触发时间',
    `revision`        INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本号，用于多实例抢占调度',
    `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 正常，1 已删除',
    PRIMARY KEY (`id`),
    KEY `idx_enabled_next_fire` (`enabled`, `next_fire_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='定时任务定义表';

-- 定时任务执行日志表
CREATE TABLE `cron_job_log` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `job_id`        BIGINT       NOT NULL COMMENT '关联 cron_job.id',
    `job_name`      VARCHAR(100) NOT NULL COMMENT '任务名称快照',
    `bean_name`     VARCHAR(200) NOT NULL COMMENT 'Bean 名称快照',
    `method_name`   VARCHAR(100) NOT NULL COMMENT '方法名称快照',
    `method_params` VARCHAR(500) NULL COMMENT '方法参数快照',
    `status`        VARCHAR(20)  NOT NULL COMMENT '执行状态：running 执行中 / succeeded 成功 / failed 失败',
    `message`       VARCHAR(2000) NULL COMMENT '结果信息：失败异常堆栈 / 停止原因等',
    `instance_ip`   VARCHAR(64)  NULL COMMENT '执行实例 IP，用于多实例部署下跨实例路由"停止任务"请求',
    `start_time`    DATETIME     NOT NULL COMMENT '开始时间',
    `end_time`      DATETIME     NULL COMMENT '结束时间，执行中为 NULL',
    `cost_ms`       BIGINT       NULL COMMENT '执行耗时（毫秒），执行中为 NULL',
    `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `deleted`       TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 正常，1 已删除',
    PRIMARY KEY (`id`),
    KEY `idx_job_id` (`job_id`),
    KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='定时任务执行日志表';
