-- 初始化脚本：按依赖顺序聚合 sql/ 目录下的单表 DDL（app → cluster → app_kubernetes_cluster → kubernetes_cluster_credential → cron_job → cron_job_log）
-- 字符集统一 utf8mb4，禁用物理外键，引用完整性由服务层保证
-- 注意：本文件由单表文件拼接生成，修改表结构请先改单表文件，再同步本文件

-- 1. app
CREATE TABLE `app` (
    `id`                   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `app_name`             VARCHAR(200) NOT NULL COMMENT '应用名，业务键，不可变',
    `programming_language` VARCHAR(50)  NULL COMMENT '编程语言，首字母大写，填语言本身，如 Java / Go / JavaScript',
    `create_time`          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`              TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 正常，1 已删除',
    PRIMARY KEY (`id`),
    KEY `idx_app_name` (`app_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应用基本信息表';

-- 2. cluster
CREATE TABLE `cluster` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `code`        VARCHAR(200) NOT NULL COMMENT '集群编码，业务键，不可变',
    `type`        VARCHAR(20)  NOT NULL COMMENT '集群类型：kubernetes / vm / bare_metal',
    `env`         VARCHAR(20)  NOT NULL COMMENT '环境：test / prod',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 正常，1 已删除',
    PRIMARY KEY (`id`),
    KEY `idx_code` (`code`),
    KEY `idx_type_env` (`type`, `env`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='集群基本信息表';

-- 3. app_kubernetes_cluster
CREATE TABLE `app_kubernetes_cluster` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `app_name`        VARCHAR(200) NOT NULL COMMENT '应用名，引用 app.app_name',
    `cluster_code`    VARCHAR(200) NOT NULL COMMENT '集群编码，引用 cluster.code（必须为 kubernetes 类型）',
    `requests_cpu`    VARCHAR(20)  NOT NULL COMMENT 'CPU 请求，K8s Quantity 格式，如 500m、2',
    `requests_memory` VARCHAR(20)  NOT NULL COMMENT '内存请求，K8s Quantity 格式，如 512Mi',
    `limits_cpu`      VARCHAR(20)  NOT NULL COMMENT 'CPU 上限，K8s Quantity 格式，如 2、1000m',
    `limits_memory`   VARCHAR(20)  NOT NULL COMMENT '内存上限，K8s Quantity 格式，如 2Gi',
    `replicas`        INT          NOT NULL COMMENT '副本数',
    `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 正常，1 已删除',
    PRIMARY KEY (`id`),
    KEY `idx_app_name` (`app_name`),
    KEY `idx_cluster_code` (`cluster_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应用-K8s 集群关联表';

-- 4. kubernetes_cluster_credential
CREATE TABLE `kubernetes_cluster_credential` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `cluster_code`    VARCHAR(200) NOT NULL COMMENT '集群编码，引用 cluster.code（必须为 kubernetes 类型），唯一',
    `api_server_url`  VARCHAR(500) NOT NULL COMMENT 'API Server 地址，如 https://192.168.10.130:6443（末尾 / 入库前去掉）',
    `token`           TEXT         NOT NULL COMMENT 'ServiceAccount Token（不含 Bearer 前缀）',
    `verify_ssl`      TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否校验 API Server 证书：1 校验，0 不校验（自签名证书集群用）',
    `server_version`  VARCHAR(50)  NULL COMMENT '最近一次保存时探测到的 gitVersion，如 v1.23.3（纯展示用）',
    `last_check_time` DATETIME     NULL COMMENT '最近一次保存时探测成功的时间',
    `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 正常，1 已删除（本期恒为 0）',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_cluster_code` (`cluster_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='K8s 集群访问凭证表';

-- 5. cron_job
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

-- 6. cron_job_log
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
