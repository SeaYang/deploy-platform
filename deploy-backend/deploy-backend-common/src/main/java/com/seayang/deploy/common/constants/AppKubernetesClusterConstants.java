package com.seayang.deploy.common.constants;

/**
 * 应用-K8s 集群关联模块相关常量定义。
 * <p>
 * 业务类（Controller / Service）中不允许直接出现魔法值字符串，所有关联模块的常量与提示信息统一在此维护。
 */
public final class AppKubernetesClusterConstants {

    private AppKubernetesClusterConstants() {
    }

    // ===== 应用-K8s 集群关联提示信息 =====

    /**
     * 关联 id 不能为空
     */
    public static final String MSG_RELATION_ID_REQUIRED = "关联 id 不能为空";

    /**
     * 应用名称不能为空
     */
    public static final String MSG_APP_NAME_REQUIRED = "应用名称不能为空";

    /**
     * 集群编码不能为空
     */
    public static final String MSG_CLUSTER_CODE_REQUIRED = "集群编码不能为空";

    /**
     * 应用名超长（参数：最大长度）
     */
    public static final String MSG_APP_NAME_TOO_LONG = "应用名长度不能超过 %d 个字符";

    /**
     * 集群编码超长（参数：最大长度）
     */
    public static final String MSG_CLUSTER_CODE_TOO_LONG = "集群编码长度不能超过 %d 个字符";

    /**
     * 应用不存在（参数：app_name）
     */
    public static final String MSG_APP_NOT_EXIST = "应用不存在：%s";

    /**
     * 集群不存在（参数：cluster_code）
     */
    public static final String MSG_CLUSTER_NOT_EXIST = "集群不存在：%s";

    /**
     * 集群不是 K8s 类型（参数：cluster_code、实际类型）
     */
    public static final String MSG_CLUSTER_NOT_KUBERNETES = "集群不是 K8s 类型，无法绑定：%s（type=%s）";

    /**
     * 关联关系已存在（参数：app_name、cluster_code）
     */
    public static final String MSG_RELATION_DUPLICATED = "应用在该集群上的部署规格已存在：%s @ %s";

    /**
     * 关联关系不存在（参数：id）
     */
    public static final String MSG_RELATION_NOT_EXIST = "关联关系不存在：%s";

    /**
     * 关联关系已不存在（参数：app_name、cluster_code）
     */
    public static final String MSG_RELATION_NOT_EXIST_BY_KEY = "关联关系不存在：%s @ %s";

    /**
     * 部署规格字段不能为空（参数：字段名）
     */
    public static final String MSG_SPEC_FIELD_REQUIRED = "部署规格字段不能为空：%s";

    /**
     * 副本数不合法
     */
    public static final String MSG_REPLICAS_INVALID = "副本数必须为大于等于 0 的整数";

    /**
     * K8s Quantity 不合法（参数：字段名、非法值）
     */
    public static final String MSG_QUANTITY_INVALID = "K8s Quantity 格式不合法：%s=%s";

    /**
     * 部署规格五个字段 + replicas 全部必填（决策 R8）
     */
    public static final String MSG_SPEC_ALL_REQUIRED = "部署规格 requestsCpu / requestsMemory / limitsCpu / limitsMemory / replicas 必须全部填写";
}
