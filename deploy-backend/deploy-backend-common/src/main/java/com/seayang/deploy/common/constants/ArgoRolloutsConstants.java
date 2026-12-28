package com.seayang.deploy.common.constants;

/**
 * Argo Rollouts 操作层相关常量定义。
 * <p>
 * 业务类中不允许直接出现魔法值字符串：API 组 / 版本 / 资源名、发布控制的 patch 内容、提示信息统一在此维护。
 * patch 内容取自 kubectl 插件源码（pkg/kubectl-argo-rollouts/cmd/{promote,abort,retry,pause}），
 * 与 {@code kubectl argo rollouts ...} 行为一致。
 * <p>
 * 日志与异常信息只允许携带 clusterCode / namespace / name / HTTP 状态，<b>严禁携带 token 明文</b>。
 */
public final class ArgoRolloutsConstants {

    private ArgoRolloutsConstants() {
    }

    // ===== API 资源标识 =====

    /** Rollout CRD 的 API 组 */
    public static final String API_GROUP = "argoproj.io";

    /** Rollout CRD 的 API 版本 */
    public static final String API_VERSION = "v1alpha1";

    /** Rollout CRD 的资源复数名（REST 路径 /apis/argoproj.io/v1alpha1/namespaces/{ns}/rollouts） */
    public static final String PLURAL = "rollouts";

    /** Rollout 对象的 kind */
    public static final String KIND = "Rollout";

    /** apiVersion 字段值：argoproj.io/v1alpha1 */
    public static final String API_VERSION_KIND = API_GROUP + "/" + API_VERSION;

    // ===== 分页 / 监听参数 =====

    /** 单次 list 的默认分页大小 */
    public static final int DEFAULT_PAGE_SIZE = 100;

    /** 单次 list 的最大翻页次数，防止 API Server 异常时死循环 */
    public static final int MAX_PAGES = 1000;

    /** watch 默认超时（秒），到期后 API Server 断开连接 */
    public static final int WATCH_TIMEOUT_SECONDS = 30;

    /** HTTP 409 Conflict，replaceWithRetry 遇到时重新 get 后再提交 */
    public static final int HTTP_CONFLICT = 409;

    /** HTTP 404 Not Found，get / delete 遇到时按"不存在"处理而非报错 */
    public static final int HTTP_NOT_FOUND = 404;

    // ===== 发布控制 patch（JSON merge patch） =====

    /** 暂停：spec.paused=true（等价 kubectl argo rollouts pause） */
    public static final String PATCH_PAUSE = "{\"spec\":{\"paused\":true}}";

    /** 恢复：spec.paused=false（等价 kubectl argo rollouts resume） */
    public static final String PATCH_RESUME = "{\"spec\":{\"paused\":false}}";

    /** 全量晋级：status.promoteFull=true（等价 kubectl argo rollouts promote --full） */
    public static final String PATCH_PROMOTE_FULL = "{\"status\":{\"promoteFull\":true}}";

    /** 全量晋级且当前处于 spec.paused=true：同时取消暂停，否则 promoteFull 不生效 */
    public static final String PATCH_PROMOTE_FULL_WHILE_PAUSED = "{\"spec\":{\"paused\":false},\"status\":{\"promoteFull\":true}}";

    /** 中止发布并回退到 stable：status.abort=true（等价 kubectl argo rollouts abort） */
    public static final String PATCH_ABORT = "{\"status\":{\"abort\":true}}";

    /** abort 之后重试：status.abort=false（等价 kubectl argo rollouts retry rollout） */
    public static final String PATCH_RETRY = "{\"status\":{\"abort\":false}}";

    // ===== watch 事件类型 =====

    public static final String EVENT_ADDED = "ADDED";

    public static final String EVENT_MODIFIED = "MODIFIED";

    public static final String EVENT_DELETED = "DELETED";

    // ===== 异常阶段（复用 KubernetesClientException.stage） =====

    /** 阶段：凭证缺失 / 地址不可达 / 证书失败 / 认证失败 / 权限不足等访问层问题 */
    public static final String STAGE_ACCESS = "ACCESS";

    /** 阶段：请求已到达 API Server 但被拒绝（404 之外的 4xx、5xx） */
    public static final String STAGE_REQUEST = "REQUEST";

    /** 阶段：参数不合法（本地校验失败，未发起请求） */
    public static final String STAGE_ARGUMENT = "ARGUMENT";

    // ===== 提示信息 =====

    /** 参数：namespace 不能为空 */
    public static final String MSG_NAMESPACE_REQUIRED = "namespace 不能为空";

    /** 参数：Rollout 名称不能为空 */
    public static final String MSG_NAME_REQUIRED = "Rollout 名称不能为空";

    /** 参数：clusterCode 不能为空（参数：最大长度） */
    public static final String MSG_CLUSTER_CODE_REQUIRED = "集群编码不能为空";

    /** 参数：maxRetries 必须 >= 1 */
    public static final String MSG_MAX_RETRIES_INVALID = "maxRetries 必须 >= 1";

    /** 参数：watch timeoutSeconds 必须 > 0 */
    public static final String MSG_WATCH_TIMEOUT_INVALID = "timeoutSeconds 必须 > 0";

    /** 参数：replicas 必须 >= 0 */
    public static final String MSG_REPLICAS_INVALID = "replicas 必须 >= 0";

    /** 操作失败（参数：操作名、clusterCode、namespace、name、HTTP 状态） */
    public static final String MSG_OPERATION_FAILED = "%s 失败, clusterCode=%s, namespace=%s, name=%s: HTTP %d";

    /** 操作失败 - 网络层（参数：操作名、clusterCode、namespace、name） */
    public static final String MSG_OPERATION_NETWORK_FAILED = "%s 失败（无法连接 API Server）, clusterCode=%s, namespace=%s, name=%s";

    /** Rollout 不存在（参数：namespace、name） */
    public static final String MSG_ROLLOUT_NOT_FOUND = "Rollout 不存在, namespace=%s, name=%s";

    /** 逐步晋级未实现 */
    public static final String MSG_PROMOTE_FULL_ONLY = "逐步晋级（promote 不带 full）需要操作 status.pauseConditions 与 currentStepIndex，当前仅支持 full=true";

    /** 翻页次数超过上限（日志用） */
    public static final String MSG_TOO_MANY_PAGES = "列出 Rollout 翻页次数超过上限, namespace=%s, 已获取数量=%d";
}
