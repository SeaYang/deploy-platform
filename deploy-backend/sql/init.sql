-- 初始化脚本：按依赖顺序聚合 sql/ 目录下的单表 DDL（app → cluster → app_kubernetes_cluster → kubernetes_cluster_credential）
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
