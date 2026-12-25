-- 集群基本信息表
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
