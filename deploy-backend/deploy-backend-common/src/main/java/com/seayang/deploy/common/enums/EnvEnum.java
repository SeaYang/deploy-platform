package com.seayang.deploy.common.enums;

/**
 * 环境枚举
 * <p>
 * 对应 cluster.env 字段，数据库存储 code 字符串。
 * 本项目采用集群级环境隔离（模式 A）：一个集群只属于一个环境，环境由集群派生，关联表不存 env。
 */
public enum EnvEnum {

    /**
     * 测试环境
     */
    TEST("test", "测试环境"),

    /**
     * 生产环境
     */
    PROD("prod", "生产环境");

    /**
     * 环境编码，存 DB
     */
    private final String code;

    /**
     * 中文描述
     */
    private final String description;

    EnvEnum(String code, String description) {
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
     * @param code 环境编码（大小写敏感）
     * @return 对应枚举，不存在返回 {@code null}
     */
    public static EnvEnum ofCode(String code) {
        if (code == null) {
            return null;
        }
        for (EnvEnum env : values()) {
            if (env.code.equals(code)) {
                return env;
            }
        }
        return null;
    }

    /**
     * 编码是否合法。
     *
     * @param code 环境编码
     * @return 合法返回 true
     */
    public static boolean isValidCode(String code) {
        return ofCode(code) != null;
    }
}
