-- 应用-K8s 集群关联表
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
