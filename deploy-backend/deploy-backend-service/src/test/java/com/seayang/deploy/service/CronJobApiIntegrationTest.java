package com.seayang.deploy.service;

import com.seayang.deploy.common.constants.CronJobConstants;
import com.seayang.deploy.service.bootstrap.Application;
import com.seayang.deploy.service.support.RestTestClientSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * 定时任务端到端接口测试（真实 MySQL deploy 库 + 本地 Redis，RANDOM_PORT）
 * <p>
 * 覆盖完整 HTTP 链路：Controller → Service → Scheduler（Redisson 执行锁）→ Repository → MySQL，
 * 以及内部接口 {@code /internal/cron-job/stop}（不要求登录态）。
 * <p>
 * 任务目标统一指向内置示例 Bean {@code platformCronJobSample}，测试数据使用 smoke_ 前缀，结束后物理清理。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = Application.class)
@AutoConfigureRestTestClient
@Import(RestTestClientSupport.class)
class CronJobApiIntegrationTest {

    private static final String PREFIX = "smoke_cron_";

    private static final String SAMPLE_BEAN = "platformCronJobSample";

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        cleanup();
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    private void cleanup() {
        jdbcTemplate.update("DELETE FROM cron_job_log WHERE job_name LIKE ?", PREFIX + "%");
        jdbcTemplate.update("DELETE FROM cron_job WHERE name LIKE ?", PREFIX + "%");
    }

    /** methodParams 在 DTO 中是 String 字段（内容为 JSON 数组文本），因此需要作为 JSON 字符串整体转义后传输 */
    private String body(String name, String method, String params, String cron, Integer enabled, String misfire, Integer concurrent) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"name\":\"").append(name).append("\",");
        sb.append("\"beanName\":\"").append(SAMPLE_BEAN).append("\",");
        sb.append("\"methodName\":\"").append(method).append("\",");
        if (params != null) {
            sb.append("\"methodParams\":\"").append(params.replace("\"", "\\\"")).append("\",");
        }
        sb.append("\"cronExpr\":\"").append(cron).append("\",");
        if (enabled != null) {
            sb.append("\"enabled\":").append(enabled).append(",");
        }
        sb.append("\"misfirePolicy\":\"").append(misfire).append("\",");
        sb.append("\"concurrent\":").append(concurrent);
        sb.append("}");
        return sb.toString();
    }

    private String uniqueName() {
        return PREFIX + "job_" + (System.nanoTime() % 1_000_000);
    }

    private Long createJob(String name, String method, String params, String cron, Integer enabled) {
        Map<?, ?> data = restTestClient.post().uri("/cron-job")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body(name, method, params, cron, enabled, "fire_now", 0))
                .exchange()
                .expectStatus().isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) data;
        @SuppressWarnings("unchecked")
        Map<String, Object> job = (Map<String, Object>) map.get("data");
        assertThat(map.get("code")).isEqualTo(200);
        assertThat(job.get("id")).isNotNull();
        assertThat(job.get("name")).isEqualTo(name);
        assertThat(job.get("beanName")).isEqualTo(SAMPLE_BEAN);
        assertThat(job.get("methodName")).isEqualTo(method);
        assertThat(job.get("enabled")).isEqualTo(enabled);
        assertThat(job.get("misfirePolicy")).isEqualTo("fire_now");
        assertThat(job.get("concurrent")).isEqualTo(0);
        // revision 为内部乐观锁字段，不对外透出
        assertThat(job).doesNotContainKey("revision");
        return ((Number) job.get("id")).longValue();
    }

    /** 手动触发任务，返回本次执行的日志 ID */
    private Long triggerJob(Long id) {
        Map<?, ?> body = restTestClient.post().uri("/cron-job/{id}/trigger", id)
                .exchange()
                .expectStatus().isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) body;
        assertThat(map.get("code")).isEqualTo(200);
        return ((Number) map.get("data")).longValue();
    }

    /** 轮询等待某条执行日志进入终态，返回其 (status, message, ...) */
    private Map<String, Object> awaitLogTerminal(Long logId) {
        await().atMost(java.time.Duration.ofSeconds(10)).pollInterval(java.time.Duration.ofMillis(200))
                .until(() -> !isRunning(logId));
        return jdbcTemplate.queryForMap(
                "SELECT status, message, cost_ms, end_time, instance_ip FROM cron_job_log WHERE id = ?", logId);
    }

    private boolean isRunning(Long logId) {
        Integer running = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM cron_job_log WHERE id = ? AND status = ?", Integer.class,
                logId, CronJobConstants.STATUS_RUNNING);
        return running != null && running > 0;
    }

    /** 等待某条执行日志进入 running（目标方法已开始执行） */
    private void awaitLogRunning(Long logId) {
        await().atMost(java.time.Duration.ofSeconds(5)).pollInterval(java.time.Duration.ofMillis(100))
                .until(() -> isRunning(logId));
    }

    // ============================== 任务定义 CRUD ==============================

    @Test
    void createShouldRejectInvalidInputsWithBusinessMessage() {
        // 非法 CRON（5 位）
        restTestClient.post().uri("/cron-job")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body(uniqueName(), "heartbeat", null, "0 * * * *", 1, "fire_now", 0))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("无效的 CRON 表达式：0 * * * *（需为 6 位：秒 分 时 日 月 周）");

        // 空名称
        restTestClient.post().uri("/cron-job")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body("  ", "heartbeat", null, "0 * * * * ?", 1, "fire_now", 0))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("任务名称不能为空");

        // 非法错过策略
        restTestClient.post().uri("/cron-job")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body(uniqueName(), "heartbeat", null, "0 * * * * ?", 1, "retry", 0))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("无效的错过执行策略：retry，可选值 fire_now / fire_once / skip");

        // Bean 不存在
        restTestClient.post().uri("/cron-job")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body(uniqueName(), "heartbeat", null, "0 * * * * ?", 1, "fire_now", 0).replace(SAMPLE_BEAN, "ghostBean"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("Bean不存在[ghostBean]");

        // 方法不存在
        restTestClient.post().uri("/cron-job")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body(uniqueName(), "noSuchMethod", null, "0 * * * * ?", 1, "fire_now", 0))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("方法不存在[platformCronJobSample.noSuchMethod[]]");

        // 方法参数不是 JSON 数组
        restTestClient.post().uri("/cron-job")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body(uniqueName(), "echo", "daily,500", "0 * * * * ?", 1, "fire_now", 0))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("方法参数必须是 JSON 数组，如 [\"daily\", 500]：daily,500");

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM cron_job WHERE name LIKE ?", Long.class, PREFIX + "%")).isZero();
    }

    @Test
    void fullCrudFlowOverHttp() {
        String name = uniqueName();
        Long id = createJob(name, "heartbeat", null, "0 * * * * ?", 0);

        // 详情
        restTestClient.get().uri("/cron-job/{id}", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.name").isEqualTo(name);

        // 分页：按名称模糊
        restTestClient.get().uri("/cron-job/page?name={n}&pageNum=1&pageSize=10", name).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.total").isEqualTo(1)
                .jsonPath("$.data.records[0].id").isEqualTo(id);

        // 分页：enabled 精确
        restTestClient.get().uri("/cron-job/page?name={n}&enabled=1&pageNum=1&pageSize=10", name).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.total").isEqualTo(0);

        // 启用：nextFireTime 被计算出来
        restTestClient.put().uri("/cron-job/{id}/enable", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);
        restTestClient.get().uri("/cron-job/{id}", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.enabled").isEqualTo(1)
                .jsonPath("$.data.nextFireTime").isNotEmpty();

        // 重复启用 → 业务错误
        restTestClient.put().uri("/cron-job/{id}/enable", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("任务已处于启用状态");

        // 修改：cron / 方法 / 参数 / 策略 / 并发；nextFireTime 重新计算
        restTestClient.put().uri("/cron-job")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"id\":" + id + ",\"name\":\"" + name + "\",\"beanName\":\"" + SAMPLE_BEAN
                        + "\",\"methodName\":\"echo\",\"methodParams\":\"[\\\"a\\\", 2, true]\","
                        + "\"cronExpr\":\"0 0 3 * * ?\",\"misfirePolicy\":\"skip\",\"concurrent\":1}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.methodName").isEqualTo("echo")
                .jsonPath("$.data.methodParams").isEqualTo("[\"a\", 2, true]")
                .jsonPath("$.data.cronExpr").isEqualTo("0 0 3 * * ?")
                .jsonPath("$.data.misfirePolicy").isEqualTo("skip")
                .jsonPath("$.data.concurrent").isEqualTo(1)
                .jsonPath("$.data.enabled").isEqualTo(1)
                .jsonPath("$.data.nextFireTime").isNotEmpty();

        // 停用：nextFireTime 置空；重复停用 → 业务错误
        restTestClient.put().uri("/cron-job/{id}/disable", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);
        restTestClient.get().uri("/cron-job/{id}", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.enabled").isEqualTo(0)
                .jsonPath("$.data.nextFireTime").doesNotExist();
        restTestClient.put().uri("/cron-job/{id}/disable", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("任务已处于停用状态");

        // 删除 → 再查不存在
        restTestClient.delete().uri("/cron-job/{id}", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200);
        restTestClient.get().uri("/cron-job/{id}", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("定时任务不存在");
    }

    @Test
    void previewAndMisfirePolicies() {
        restTestClient.get().uri("/cron-job/preview?cronExpr={c}", "0 0 3 * * ?").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.valid").isEqualTo(true)
                .jsonPath("$.data.nextFireTime").isNotEmpty()
                .jsonPath("$.data.upcomingFireTimes.length()").isEqualTo(5);

        // 7 位（含年）表达式不被 Spring CronExpression 支持：valid=false 而不是报错，便于前端实时提示
        restTestClient.get().uri("/cron-job/preview?cronExpr={c}", "0 0 0 1 1 ? 2020").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.valid").isEqualTo(false)
                .jsonPath("$.data.nextFireTime").doesNotExist()
                .jsonPath("$.data.upcomingFireTimes").isEmpty();

        // 非法表达式：valid=false 而不是报错，便于前端实时提示
        restTestClient.get().uri("/cron-job/preview?cronExpr={c}", "abc").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.valid").isEqualTo(false);

        restTestClient.get().uri("/cron-job/misfire-policies").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.length()").isEqualTo(3)
                .jsonPath("$.data[0].code").isEqualTo("fire_now")
                .jsonPath("$.data[2].code").isEqualTo("skip");
    }

    // ============================== 执行：手动触发 / 成功 / 失败 / 停止 ==============================

    @Test
    void manualTriggerShouldExecuteAndRecordSucceededLog() {
        String name = uniqueName();
        // 停用任务也可以手动触发
        Long id = createJob(name, "echo", "[\"it\", 2, true]", "0 0 3 * * ?", 0);

        Long logId = triggerJob(id);

        Map<String, Object> log = awaitLogTerminal(logId);
        assertThat(log.get("status")).isEqualTo(CronJobConstants.STATUS_SUCCEEDED);
        assertThat(log.get("message")).isNull();
        assertThat(((Number) log.get("cost_ms")).longValue()).isGreaterThanOrEqualTo(0);
        assertThat(log.get("end_time")).isNotNull();
        assertThat(log.get("instance_ip")).isNotNull();

        // 日志接口：详情 + 分页（按 jobId）
        restTestClient.get().uri("/cron-job/log/{id}", logId).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.id").isEqualTo(logId)
                .jsonPath("$.data.jobId").isEqualTo(id)
                .jsonPath("$.data.jobName").isEqualTo(name)
                .jsonPath("$.data.status").isEqualTo("succeeded")
                .jsonPath("$.data.methodParams").isEqualTo("[\"it\", 2, true]");

        restTestClient.get().uri("/cron-job/log/page?jobId={id}&status=succeeded&pageNum=1&pageSize=10", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.total").isEqualTo(1)
                .jsonPath("$.data.records[0].id").isEqualTo(logId);

        // 已结束的日志再停止 → false（不触发停止流程）
        restTestClient.post().uri("/cron-job/log/{id}/stop", logId).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data").isEqualTo(false);

        // 任务手动触发不改变任务定义本身（仍为停用，无 nextFireTime）
        restTestClient.get().uri("/cron-job/{id}", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.enabled").isEqualTo(0)
                .jsonPath("$.data.nextFireTime").doesNotExist();
    }

    @Test
    void failingTargetShouldRecordStackTraceInLog() {
        Long id = createJob(uniqueName(), "fail", null, "0 0 3 * * ?", 0);

        Long logId = triggerJob(id);

        Map<String, Object> log = awaitLogTerminal(logId);
        assertThat(log.get("status")).isEqualTo(CronJobConstants.STATUS_FAILED);
        String message = (String) log.get("message");
        assertThat(message).contains("IllegalStateException").contains("sample job failed on purpose");
        // message 列为 VARCHAR(2000)：超长堆栈必须被截断而不是写入失败
        assertThat(message.length()).isLessThanOrEqualTo(2000);
    }

    @Test
    void stopRunningJobShouldMarkFailedAndInterruptThread() {
        // concurrent=0 走 Redisson 执行锁，验证真实 Redis 上的加锁 / 解锁链路
        Long id = createJob(uniqueName(), "sleep", "[30000]", "0 0 3 * * ?", 0);

        Long logId = triggerJob(id);

        // 等任务进入 running（日志已插入且目标方法开始睡眠）
        awaitLogRunning(logId);

        // 停止：返回 true，日志被 CAS 标记为 failed / 手动停止，线程中断后执行线程不再覆盖终态
        restTestClient.post().uri("/cron-job/log/{id}/stop", logId).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data").isEqualTo(true);

        Map<String, Object> log = awaitLogTerminal(logId);
        assertThat(log.get("status")).isEqualTo(CronJobConstants.STATUS_FAILED);
        assertThat(log.get("message")).isEqualTo(CronJobConstants.LOG_MSG_MANUAL_STOPPED);

        // 内部接口（实例间调用）：对已结束的日志返回 false，且不要求登录态
        restTestClient.post().uri("/internal/cron-job/stop/{id}", logId)
                .header("x-user-id", "")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data").isEqualTo(false);
    }

    @Test
    void forbidConcurrentSecondTriggerShouldBeRejectedWhileFirstRunning() {
        Long id = createJob(uniqueName(), "sleep", "[30000]", "0 0 3 * * ?", 0);

        Long firstLogId = triggerJob(id);
        awaitLogRunning(firstLogId);

        // 第二次触发：已有 running 记录，应被并发校验拒绝
        Long secondLogId = triggerJob(id);

        Map<String, Object> second = awaitLogTerminal(secondLogId);
        assertThat(second.get("status")).isEqualTo(CronJobConstants.STATUS_FAILED);
        assertThat(second.get("message")).isEqualTo(CronJobConstants.LOG_MSG_CONCURRENT_REJECTED);

        // 清理：停止第一个，释放线程
        restTestClient.post().uri("/cron-job/log/{id}/stop", firstLogId).exchange().expectStatus().isOk();
    }

    @Test
    void schedulerShouldPickUpEnabledDueJobAutomatically() {
        // 启用 + 已到期的 nextFireTime：调度器每秒扫描，应自动抢占执行一次
        String name = uniqueName();
        Long id = createJob(name, "echo", "[\"scheduled\", 1, false]", "0 0 3 * * ?", 1);
        jdbcTemplate.update("UPDATE cron_job SET next_fire_time = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE id = ?", id);

        // 等待调度器执行并写终态
        await().atMost(java.time.Duration.ofSeconds(10)).pollInterval(java.time.Duration.ofMillis(300))
                .until(() -> {
                    Integer terminal = jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM cron_job_log WHERE job_id = ? AND status <> ?", Integer.class,
                            id, CronJobConstants.STATUS_RUNNING);
                    return terminal != null && terminal >= 1;
                });

        Map<String, Object> log = jdbcTemplate.queryForMap(
                "SELECT status FROM cron_job_log WHERE job_id = ? ORDER BY id DESC LIMIT 1", id);
        assertThat(log.get("status")).isEqualTo(CronJobConstants.STATUS_SUCCEEDED);

        // 抢占后：revision +1，last_fire_time 写入，next_fire_time 推进到未来（明天 3 点）
        Map<String, Object> job = jdbcTemplate.queryForMap(
                "SELECT revision, last_fire_time, next_fire_time FROM cron_job WHERE id = ?", id);
        assertThat(((Number) job.get("revision")).intValue()).isEqualTo(1);
        assertThat(job.get("last_fire_time")).isNotNull();
        assertThat(toEpochMillis(job.get("next_fire_time"))).isGreaterThan(System.currentTimeMillis());
    }

    /** MySQL Connector/J 9 对 DATETIME 返回 LocalDateTime（queryForMap），兼容 Timestamp 两种驱动行为 */
    private static long toEpochMillis(Object value) {
        if (value instanceof java.time.LocalDateTime localDateTime) {
            return localDateTime.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        }
        return ((java.util.Date) value).getTime();
    }

    @Test
    void disabledJobShouldNeverBeScheduled() {
        Long id = createJob(uniqueName(), "heartbeat", null, "0 0 3 * * ?", 0);
        jdbcTemplate.update("UPDATE cron_job SET next_fire_time = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE id = ?", id);

        // 调度器扫描 3 轮（fixedDelay=1s）后仍不应有执行日志
        await().during(java.time.Duration.ofSeconds(3)).atMost(java.time.Duration.ofSeconds(5))
                .until(() -> Integer.valueOf(0).equals(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM cron_job_log WHERE job_id = ?", Integer.class, id)));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT revision FROM cron_job WHERE id = ?", Integer.class, id)).isZero();
    }

    @Test
    void getLogShouldReturnBusinessErrorWhenNotExist() {
        restTestClient.get().uri("/cron-job/log/{id}", 999_999_999L).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(500)
                .jsonPath("$.message").isEqualTo("执行日志不存在");
    }

    @Test
    void logPageShouldSupportStatusFilterAcrossJobs() {
        Long ok = createJob(uniqueName(), "heartbeat", null, "0 0 3 * * ?", 0);
        Long bad = createJob(uniqueName(), "fail", null, "0 0 3 * * ?", 0);
        Long okLog = triggerJob(ok);
        Long badLog = triggerJob(bad);
        awaitLogTerminal(okLog);
        awaitLogTerminal(badLog);

        // 跨任务按 status=failed 过滤：分页结果中只应有 badLog，且不含 okLog
        restTestClient.get().uri("/cron-job/log/page?status=failed&pageNum=1&pageSize=50").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(200)
                .jsonPath("$.data.records[?(@.id == " + badLog + ")]").isNotEmpty()
                .jsonPath("$.data.records[?(@.id == " + okLog + ")]").isEmpty();

        // 按 jobId 过滤 + status=succeeded：只含 okLog
        restTestClient.get().uri("/cron-job/log/page?jobId={id}&status=succeeded&pageNum=1&pageSize=50", ok).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.total").isEqualTo(1)
                .jsonPath("$.data.records[0].id").isEqualTo(okLog);
    }
}
