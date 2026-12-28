package com.seayang.deploy.common.constants;

/**
 * K8s 集群访问凭证模块相关常量定义。
 * <p>
 * 业务类（Controller / Service / k8s 客户端）中不允许直接出现魔法值字符串，凭证模块的常量与提示信息统一在此维护。
 * 所有日志与异常信息只允许携带 clusterCode / apiServerUrl / HTTP 状态，<b>严禁携带 token 明文</b>。
 */
public final class KubernetesClusterCredentialConstants {

    private KubernetesClusterCredentialConstants() {
    }

    // ===== 字段约束 =====

    /** API Server 地址最大长度（api_server_url VARCHAR(500)） */
    public static final int MAX_API_SERVER_URL_LENGTH = 500;

    /** 集群版本最大长度（server_version VARCHAR(50)） */
    public static final int MAX_SERVER_VERSION_LENGTH = 50;

    /** 集群编码最大长度（cluster_code VARCHAR(200)） */
    public static final int MAX_CLUSTER_CODE_LENGTH = 200;

    /** Token 脱敏保留的末尾位数 */
    public static final int TOKEN_MASK_KEEP_LENGTH = 4;

    /** Token 脱敏前缀 */
    public static final String TOKEN_MASK_PREFIX = "****";

    /** client-java 的 apiKey 前缀，与 setApiKey 拼成 "Authorization: Bearer {token}" */
    public static final String BEARER_PREFIX = "Bearer";

    // ===== 连接探测阶段 =====

    /** 探测阶段：地址不可达 / 证书校验失败（第一步 GET /version 失败） */
    public static final String STAGE_CONNECT = "CONNECT";

    /** 探测阶段：token 无效或已过期（listPods 401） */
    public static final String STAGE_AUTH = "AUTH";

    /** 探测阶段：token 有效但 RBAC 权限不足（listPods 403） */
    public static final String STAGE_FORBIDDEN = "FORBIDDEN";

    /** 探测阶段：两步均通过 */
    public static final String STAGE_OK = "OK";

    /** 探测阶段：其他 HTTP 异常 / 响应解析失败 */
    public static final String STAGE_UNKNOWN = "UNKNOWN";

    // ===== 探测结果提示 =====

    /** 探测成功 */
    public static final String MSG_TEST_SUCCESS = "连接成功";

    /** 地址不可达 */
    public static final String MSG_CONNECT_FAILED = "无法连接到 API Server，请检查地址、网络与防火墙";

    /** 证书校验失败 */
    public static final String MSG_SSL_FAILED = "证书校验失败，若为自签名证书请关闭「校验证书」";

    /** token 无效 */
    public static final String MSG_AUTH_FAILED = "Token 无效或已过期";

    /** 权限不足（CD 身份按 RBAC 必有 pods 读权限，403 通常意味着 token 配错或授错了角色） */
    public static final String MSG_FORBIDDEN = "Token 认证通过，但缺少 pods 读取权限（403），请为该 ServiceAccount 授予 pods 的 get/list 权限，或改用权限更全的 Token";

    /** /version 返回 401 */
    public static final String MSG_VERSION_UNAUTHORIZED = "API Server 拒绝匿名访问 /version（HTTP 401），请确认集群是否关闭了匿名访问，或改用带 token 的探测方式";

    /** /version 返回 403 */
    public static final String MSG_VERSION_FORBIDDEN = "API Server 拒绝匿名访问 /version（HTTP 403），请确认集群是否关闭了匿名访问，或改用带 token 的探测方式";

    /** 服务端异常（参数：HTTP 状态码） */
    public static final String MSG_SERVER_ERROR = "API Server 返回异常（HTTP %d）";

    /** 响应解析失败 */
    public static final String MSG_PARSE_FAILED = "API Server 响应解析失败";

    /** 探测异常（参数：异常类名） */
    public static final String MSG_TEST_ERROR = "连接测试失败：%s";

    // ===== 入参校验提示 =====

    /** 集群编码不能为空 */
    public static final String MSG_CLUSTER_CODE_REQUIRED = "集群编码不能为空";

    /** 集群编码超长（参数：最大长度） */
    public static final String MSG_CLUSTER_CODE_TOO_LONG = "集群编码长度不能超过 %d 个字符";

    /** 集群不存在（参数：cluster_code） */
    public static final String MSG_CLUSTER_NOT_EXIST = "集群不存在：%s";

    /** 集群不是 K8s 类型（参数：cluster_code、实际类型） */
    public static final String MSG_CLUSTER_NOT_KUBERNETES = "集群不是 K8s 类型，无法配置凭证：%s（type=%s）";

    /** API Server 地址不能为空 */
    public static final String MSG_API_SERVER_URL_REQUIRED = "API Server 地址不能为空";

    /** API Server 地址格式错误 */
    public static final String MSG_API_SERVER_URL_INVALID = "API Server 地址必须以 http:// 或 https:// 开头";

    /** API Server 地址超长（参数：最大长度） */
    public static final String MSG_API_SERVER_URL_TOO_LONG = "API Server 地址长度不能超过 %d 个字符";

    /** Token 不能为空 */
    public static final String MSG_TOKEN_REQUIRED = "Token 不能为空";

    /** 测试接口：clusterCode 与 apiServerUrl 至少一个非空 */
    public static final String MSG_TEST_PARAMS_REQUIRED = "集群编码与 API Server 地址至少填写一个";

    /** 测试接口：token 无来源（clusterCode 为空且 token 为空） */
    public static final String MSG_TEST_TOKEN_REQUIRED = "未填写 Token，且未指定集群编码，无法确定要测试的 Token";

    /** 测试接口：clusterCode 指定的集群不存在或未配置凭证 */
    public static final String MSG_CREDENTIAL_NOT_CONFIGURED = "集群 %s 尚未配置 K8s 访问凭证";

    /** 凭证已存在（并发保存撞唯一索引） */
    public static final String MSG_CREDENTIAL_DUPLICATED = "凭证已存在，请刷新后重试";

    /** 保存前探测失败的前缀（后接探测 message） */
    public static final String MSG_SAVE_TEST_FAILED = "连接测试失败，已拒绝保存：%s";
}
