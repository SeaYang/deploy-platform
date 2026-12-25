package com.seayang.deploy.common.enums;

/**
 * 编程语言枚举
 * <p>
 * 对应 app.programming_language 字段，数据库存储 code 字符串（即语言本身的显示名，首字母大写）。
 * 注意填语言本身，不填框架或运行时（Node.js / Vue.js / React.js 都是 JavaScript 的应用形态，统一填 JavaScript）。
 */
public enum ProgrammingLanguageEnum {

    /**
     * Java
     */
    JAVA("Java", "Java"),

    /**
     * Go
     */
    GO("Go", "Go"),

    /**
     * JavaScript（含 Node.js / Vue.js / React.js 等应用形态）
     */
    JAVASCRIPT("JavaScript", "JavaScript");

    /**
     * 语言编码，存 DB（与显示名一致）
     */
    private final String code;

    /**
     * 中文 / 显示描述
     */
    private final String description;

    ProgrammingLanguageEnum(String code, String description) {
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
     * 根据编码解析为枚举（大小写敏感，与 DB 存储值保持一致）。
     *
     * @param code 语言编码
     * @return 对应枚举，不存在返回 {@code null}
     */
    public static ProgrammingLanguageEnum ofCode(String code) {
        if (code == null) {
            return null;
        }
        for (ProgrammingLanguageEnum language : values()) {
            if (language.code.equals(code)) {
                return language;
            }
        }
        return null;
    }

    /**
     * 编码是否合法。
     *
     * @param code 语言编码
     * @return 合法返回 true
     */
    public static boolean isValidCode(String code) {
        return ofCode(code) != null;
    }
}
