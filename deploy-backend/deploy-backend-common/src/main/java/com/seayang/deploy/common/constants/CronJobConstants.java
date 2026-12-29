package com.seayang.deploy.common.constants;

/**
 * 定时任务模块相关常量定义。
 * <p>
 * 业务类（Controller / Service / Scheduler）中不允许直接出现魔法值字符串，
 * 执行状态、字段长度上限、校验提示信息统一在此维护。
 */
public final class CronJobConstants {

    private CronJobConstants() {
    }

    // ===== 执行状态（cron_job_log.status） =====

    /** 执行中 */
    public static final String STATUS_RUNNING = "running";

    /** 执行成功 */
    public static final String STATUS_SUCCEEDED = "succeeded";

    /** 执行失败（含业务异常 / 手动停止 / 并发拒绝 / 未获锁） */
    public static final String STATUS_FAILED = "failed";

    // ===== 分布式锁 =====

    /** 执行锁 key（不含 deploy.lock.key-prefix 前缀，由 LockKeyGenerator 自动添加），参数：jobId */
    public static final String LOCK_KEY_EXECUTE = "cron-job:execute:%d";

    /** 执行锁租约下限（秒）：覆盖触发间隔极短的任务，避免锁在任务执行中途过期 */
    public static final int LOCK_LEASE_FLOOR_SECONDS = 120;

    // ===== 字段长度上限（与 cron_job 表定义一致） =====

    public static final int NAME_MAX_LENGTH = 100;

    public static final int BEAN_NAME_MAX_LENGTH = 200;

    public static final int METHOD_NAME_MAX_LENGTH = 100;

    public static final int METHOD_PARAMS_MAX_LENGTH = 500;

    public static final int CRON_EXPR_MAX_LENGTH = 128;

    // ===== 提示信息 =====

    /** 任务名称不能为空 */
    public static final String MSG_NAME_REQUIRED = "任务名称不能为空";

    /** 任务名称超长（参数：最大长度） */
    public static final String MSG_NAME_TOO_LONG = "任务名称长度不能超过 %d 个字符";

    /** Bean 名称不能为空 */
    public static final String MSG_BEAN_NAME_REQUIRED = "Bean 名称不能为空";

    /** Bean 名称超长（参数：最大长度） */
    public static final String MSG_BEAN_NAME_TOO_LONG = "Bean 名称长度不能超过 %d 个字符";

    /** 方法名称不能为空 */
    public static final String MSG_METHOD_NAME_REQUIRED = "方法名称不能为空";

    /** 方法名称超长（参数：最大长度） */
    public static final String MSG_METHOD_NAME_TOO_LONG = "方法名称长度不能超过 %d 个字符";

    /** 方法参数超长（参数：最大长度） */
    public static final String MSG_METHOD_PARAMS_TOO_LONG = "方法参数长度不能超过 %d 个字符";

    /** CRON 表达式不能为空 */
    public static final String MSG_CRON_EXPR_REQUIRED = "CRON 表达式不能为空";

    /** CRON 表达式超长（参数：最大长度） */
    public static final String MSG_CRON_EXPR_TOO_LONG = "CRON 表达式长度不能超过 %d 个字符";

    /** CRON 表达式不合法（参数：表达式） */
    public static final String MSG_CRON_EXPR_INVALID = "无效的 CRON 表达式：%s（需为 6 位：秒 分 时 日 月 周）";

    /** 错过执行策略不合法（参数：策略值） */
    public static final String MSG_MISFIRE_POLICY_INVALID = "无效的错过执行策略：%s，可选值 fire_now / fire_once / skip";

    /** 方法参数不是合法的 JSON 数组（参数：原始值） */
    public static final String MSG_METHOD_PARAMS_INVALID = "方法参数必须是 JSON 数组，如 [\"daily\", 500]：%s";

    /** Bean 或方法不存在（参数：JobInvokeUtil 抛出的 IllegalState 信息） */
    public static final String MSG_BEAN_METHOD_INVALID = "%s";

    /** 任务 ID 不能为空 */
    public static final String MSG_JOB_ID_REQUIRED = "任务 id 不能为空";

    /** 任务不存在 */
    public static final String MSG_JOB_NOT_EXIST = "定时任务不存在";

    /** 执行日志不存在 */
    public static final String MSG_LOG_NOT_EXIST = "执行日志不存在";

    /** 任务已处于目标启用状态，无需重复操作（参数：启用 / 停用） */
    public static final String MSG_JOB_ALREADY_IN_STATE = "任务已处于%s状态";

    // ===== 执行日志 message 文案 =====

    /** 禁止并发：已有同任务的执行记录处于 running */
    public static final String LOG_MSG_CONCURRENT_REJECTED = "已有执行中的记录，禁止并发";

    /** 未获取到执行锁：其他实例正在执行同一任务 */
    public static final String LOG_MSG_LOCK_NOT_ACQUIRED = "未能获取执行锁，可能有其他实例正在执行";

    /** 执行线程收到中断（由手动停止触发） */
    public static final String LOG_MSG_INTERRUPTED = "任务被中断";

    /** 手动停止：由 stopLog 在 DB 侧 CAS 写入的终态 */
    public static final String LOG_MSG_MANUAL_STOPPED = "手动停止";

    /** 线程池打满被拒绝执行 */
    public static final String LOG_MSG_REJECTED = "执行线程池已满，本次触发被丢弃";
}
