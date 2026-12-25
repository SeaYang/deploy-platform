package com.seayang.deploy.common.enums;

/**
 * 集群类型枚举
 * <p>
 * 对应 cluster.type 字段，数据库存储 code 字符串。
 * 只有 KUBERNETES 类型的集群才能被 app_kubernetes_cluster 引用。
 */
public enum ClusterTypeEnum {

    /**
     * K8s 集群
     */
    KUBERNETES("kubernetes", "K8s 集群"),

    /**
     * 虚拟机组成的主机集群
     */
    VM("vm", "虚拟机集群"),

    /**
     * 物理机集群
     */
    BARE_METAL("bare_metal", "物理机集群");

    /**
     * 类型编码，存 DB
     */
    private final String code;

    /**
     * 中文描述
     */
    private final String description;

    ClusterTypeEnum(String code, String description) {
        this.code = code;
        this.description = description;
    }

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    /**
     * 根据编码解析为枚举。
     *
     * @param code 类型编码（大小写敏感）
     * @return 对应枚举，不存在返回 {@code null}
     */
    public static ClusterTypeEnum ofCode(String code) {
        if (code == null) {
            return null;
        }
        for (ClusterTypeEnum type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return null;
    }

    /**
     * 编码是否合法。
     *
     * @param code 类型编码
     * @return 合法返回 true
     */
    public static boolean isValidCode(String code) {
        return ofCode(code) != null;
    }
}
