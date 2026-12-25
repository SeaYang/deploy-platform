-- 应用基本信息表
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
