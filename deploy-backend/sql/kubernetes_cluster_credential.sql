-- K8s 集群访问凭证表
-- 一个 K8s 集群最多一条凭证（uk_cluster_code 唯一索引）；本期无删除业务，deleted 恒为 0，仅与其他表结构统一。
-- token 为 ServiceAccount Token 明文（不含 "Bearer " 前缀），接口永不回显明文，只返回末 4 位脱敏值。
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
