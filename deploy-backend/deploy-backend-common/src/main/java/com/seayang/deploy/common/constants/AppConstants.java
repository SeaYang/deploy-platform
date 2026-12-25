package com.seayang.deploy.common.constants;

/**
 * 应用基础信息模块相关常量定义。
 * <p>
 * 业务类（Controller / Service）中不允许直接出现魔法值字符串，所有应用模块的常量与提示信息统一在此维护。
 */
public final class AppConstants {

    private AppConstants() {
    }

    // ===== 应用基础信息提示信息 =====

    /**
     * 应用名称不能为空
     */
    public static final String MSG_APP_NAME_REQUIRED = "应用名称不能为空";

    /**
     * 应用名称超长（参数：最大长度）
     */
    public static final String MSG_APP_NAME_TOO_LONG = "应用名称长度不能超过 %d 个字符";

    /**
     * 编程语言不合法（参数：非法值）
     */
    public static final String MSG_PROGRAMMING_LANGUAGE_INVALID = "编程语言不合法：%s，可选值 Java / Go / JavaScript";

    /**
     * 应用 id 不能为空
     */
    public static final String MSG_APP_ID_REQUIRED = "应用 id 不能为空";

    /**
     * 应用不存在
     */
    public static final String MSG_APP_NOT_EXIST = "应用不存在";

    /**
     * 应用名称已存在（参数：app_name）
     */
    public static final String MSG_APP_NAME_DUPLICATED = "应用名称已存在：%s";

    /**
     * 应用不支持修改（决策 D7：应用与集群只新增、查询）
     */
    public static final String MSG_APP_UPDATE_NOT_SUPPORTED = "应用不支持修改，仅支持新增与查询";

    /**
     * 应用不支持删除（决策 D7：应用与集群只新增、查询）
     */
    public static final String MSG_APP_DELETE_NOT_SUPPORTED = "应用不支持删除，仅支持新增与查询";
}
