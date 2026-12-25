package com.seayang.deploy.common.constants;

/**
 * 集群基础信息模块相关常量定义。
 * <p>
 * 业务类（Controller / Service）中不允许直接出现魔法值字符串，所有集群模块的常量与提示信息统一在此维护。
 */
public final class ClusterConstants {

    private ClusterConstants() {
    }

    // ===== 集群基础信息提示信息 =====

    /**
     * 集群编码不能为空
     */
    public static final String MSG_CLUSTER_CODE_REQUIRED = "集群编码不能为空";

    /**
     * 集群编码超长（参数：最大长度）
     */
    public static final String MSG_CLUSTER_CODE_TOO_LONG = "集群编码长度不能超过 %d 个字符";

    /**
     * 集群类型不合法（参数：非法值）
     */
    public static final String MSG_CLUSTER_TYPE_INVALID = "集群类型不合法：%s，可选值 kubernetes / vm / bare_metal";

    /**
     * 环境不合法（参数：非法值）
     */
    public static final String MSG_CLUSTER_ENV_INVALID = "环境不合法：%s，可选值 test / prod";

    /**
     * 集群 id 不能为空
     */
    public static final String MSG_CLUSTER_ID_REQUIRED = "集群 id 不能为空";

    /**
     * 集群不存在
     */
    public static final String MSG_CLUSTER_NOT_EXIST = "集群不存在";

    /**
     * 集群编码已存在（参数：code）
     */
    public static final String MSG_CLUSTER_CODE_DUPLICATED = "集群编码已存在：%s";

    /**
     * 集群不支持修改（决策 D7：应用与集群只新增、查询）
     */
    public static final String MSG_CLUSTER_UPDATE_NOT_SUPPORTED = "集群不支持修改，仅支持新增与查询";

    /**
     * 集群不支持删除（决策 D7：应用与集群只新增、查询）
     */
    public static final String MSG_CLUSTER_DELETE_NOT_SUPPORTED = "集群不支持删除，仅支持新增与查询";
}
