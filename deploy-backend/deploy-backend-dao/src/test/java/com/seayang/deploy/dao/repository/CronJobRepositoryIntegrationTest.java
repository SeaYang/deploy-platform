package com.seayang.deploy.dao.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seayang.deploy.common.constants.CronJobConstants;
import com.seayang.deploy.dao.BaseDaoIntegrationTest;
import com.seayang.deploy.dao.entity.CronJob;
import com.seayang.deploy.dao.entity.CronJobLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CronJob / CronJobLog Repository 集成测试（真实 MySQL，验证 CAS 抢占、CAS 终态更新与并发计数 SQL）
 */
class CronJobRepositoryIntegrationTest extends BaseDaoIntegrationTest {

    @Autowired
    private CronJobRepository cronJobRepository;

    @Autowired
    private CronJobLogRepository cronJobLogRepository;

    private String name;

    @BeforeEach
    void init() {
        cleanupCronData();
        name = unique("cron-job");
    }

    @AfterEach
    void tearDown() {
        cleanupCronData();
    }

    /** 按前缀物理清理两张表的测试数据（先清日志再清任务） */
    private void cleanupCronData() {
        jdbcTemplate.update("DELETE FROM cron_job_log WHERE job_name LIKE ?", TEST_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM cron_job WHERE name LIKE ?", TEST_PREFIX + "%");
    }

    private CronJob insertJob(int enabled, Date nextFireTime) {
        CronJob job = new CronJob();
        job.setName(name);
        job.setBeanName("platformCronJobSample");
        job.setMethodName("heartbeat");
        job.setCronExpr("0 * * * * ?");
        job.setEnabled(enabled);
        job.setMisfirePolicy("fire_now");
        job.setConcurrent(0);
        job.setNextFireTime(nextFireTime);
        job.setRevision(0);
        cronJobRepository.insert(job);
        return job;
    }

    private CronJobLog insertLog(CronJob job, String status) {
        CronJobLog log = new CronJobLog();
        log.setJobId(job.getId());
        log.setJobName(job.getName());
        log.setBeanName(job.getBeanName());
        log.setMethodName(job.getMethodName());
        log.setStatus(status);
        log.setInstanceIp("127.0.0.1");
        log.setStartTime(new Date());
        cronJobLogRepository.insert(log);
        return log;
    }

    // ============================== cron_job ==============================

    @Test
    void insertAndSelectByIdShouldMapAllColumns() {
        Date next = new Date();
        CronJob job = insertJob(1, next);

        assertNotNull(job.getId());
        CronJob loaded = cronJobRepository.selectById(job.getId());
        assertEquals(name, loaded.getName());
        assertEquals("platformCronJobSample", loaded.getBeanName());
        assertEquals("heartbeat", loaded.getMethodName());
        assertEquals("0 * * * * ?", loaded.getCronExpr());
        assertEquals(1, loaded.getEnabled());
        assertEquals("fire_now", loaded.getMisfirePolicy());
        assertEquals(0, loaded.getConcurrent());
        assertEquals(0, loaded.getRevision());
        assertEquals(0, loaded.getDeleted());
        assertNotNull(loaded.getCreateTime());
        assertNotNull(loaded.getUpdateTime());
        assertTrue(Math.abs(loaded.getNextFireTime().getTime() - next.getTime()) < 1000);
    }

    @Test
    void listDueJobsShouldReturnOnlyEnabledAndDue() {
        insertJob(1, new Date(System.currentTimeMillis() - 1_000));
        insertJob(1, new Date(System.currentTimeMillis() + 3600_000));
        insertJob(0, new Date(System.currentTimeMillis() - 1_000));

        List<CronJob> due = cronJobRepository.listDueJobs(new Date());

        assertEquals(1, due.size());
        assertEquals(1, due.get(0).getEnabled());
        assertTrue(due.get(0).getNextFireTime().getTime() <= System.currentTimeMillis());
    }

    @Test
    void claimAndScheduleShouldSucceedOncePerRevision() {
        Date originalNext = new Date(System.currentTimeMillis() - 1_000);
        CronJob job = insertJob(1, originalNext);
        Date newNext = wholeSecond(new Date(System.currentTimeMillis() + 60_000));
        Date now = wholeSecond(new Date());

        // 第一次抢占：revision 匹配 → 成功，revision +1（DATETIME 精度为秒，时间按秒比较）
        assertEquals(1, cronJobRepository.claimAndSchedule(job.getId(), 0, newNext, now));
        CronJob after = cronJobRepository.selectById(job.getId());
        assertEquals(1, after.getRevision());
        assertSameSecond(newNext, after.getNextFireTime());
        assertSameSecond(now, after.getLastFireTime());

        // 第二次用旧 revision 抢占：模拟另一实例同时扫描 → 失败
        assertEquals(0, cronJobRepository.claimAndSchedule(job.getId(), 0, new Date(), new Date()));
        // 用新 revision 抢占：成功（模拟下一轮扫描）
        assertEquals(1, cronJobRepository.claimAndSchedule(job.getId(), 1, newNext, now));
    }

    @Test
    void claimAndScheduleShouldFailWhenDisabledOrDeleted() {
        CronJob disabled = insertJob(0, new Date(System.currentTimeMillis() - 1_000));
        assertEquals(0, cronJobRepository.claimAndSchedule(disabled.getId(), 0, new Date(), new Date()));

        CronJob deleted = insertJob(1, new Date(System.currentTimeMillis() - 1_000));
        cronJobRepository.deleteById(deleted.getId());
        assertEquals(0, cronJobRepository.claimAndSchedule(deleted.getId(), 0, new Date(), new Date()));
        assertNull(cronJobRepository.selectById(deleted.getId()));
    }

    @Test
    void updateDefinitionShouldResetRevisionAndWriteNullParams() {
        CronJob job = insertJob(1, new Date());
        cronJobRepository.claimAndSchedule(job.getId(), 0, new Date(), new Date());
        assertEquals(1, cronJobRepository.selectById(job.getId()).getRevision());

        CronJob update = new CronJob();
        update.setId(job.getId());
        update.setName(name);
        update.setBeanName("platformCronJobSample");
        update.setMethodName("echo");
        update.setMethodParams("[\"a\", 1, true]");
        update.setCronExpr("0 0 3 * * ?");
        update.setMisfirePolicy("skip");
        update.setConcurrent(1);
        Date next = new Date();
        update.setNextFireTime(next);
        cronJobRepository.updateDefinition(update);

        CronJob after = cronJobRepository.selectById(job.getId());
        assertEquals(0, after.getRevision());
        assertEquals("echo", after.getMethodName());
        assertEquals("[\"a\", 1, true]", after.getMethodParams());
        assertEquals("0 0 3 * * ?", after.getCronExpr());
        assertEquals("skip", after.getMisfirePolicy());
        assertEquals(1, after.getConcurrent());

        // methodParams 清空为 null 也必须真正写回（updateById 会跳过 null 字段）
        update.setMethodParams(null);
        cronJobRepository.updateDefinition(update);
        assertNull(cronJobRepository.selectById(job.getId()).getMethodParams());
    }

    @Test
    void updateEnabledShouldToggleNextFireTimeAndResetRevision() {
        CronJob job = insertJob(1, new Date());
        cronJobRepository.claimAndSchedule(job.getId(), 0, new Date(), new Date());

        cronJobRepository.updateEnabled(job.getId(), 0, null);
        CronJob disabled = cronJobRepository.selectById(job.getId());
        assertEquals(0, disabled.getEnabled());
        assertNull(disabled.getNextFireTime());
        assertEquals(0, disabled.getRevision());

        Date next = wholeSecond(new Date());
        cronJobRepository.updateEnabled(job.getId(), 1, next);
        CronJob enabled = cronJobRepository.selectById(job.getId());
        assertEquals(1, enabled.getEnabled());
        assertSameSecond(next, enabled.getNextFireTime());
    }

    /** MySQL DATETIME 只保留到秒，且驱动会对毫秒四舍五入（.500+ 进位），测试用整秒的 Date 构造输入并按秒比较 */
    private static Date wholeSecond(Date date) {
        return new Date(date.getTime() - date.getTime() % 1000);
    }

    private static void assertSameSecond(Date expected, Date actual) {
        assertNotNull(actual);
        assertEquals(expected.getTime() / 1000, actual.getTime() / 1000);
    }

    @Test
    void pageQueryShouldFilterByNameAndEnabled() {
        String base = unique("cron-page");
        for (int i = 0; i < 3; i++) {
            name = base + "-" + i;
            insertJob(i % 2, new Date());
        }

        IPage<CronJob> byName = cronJobRepository.pageQuery(1, 10, new LambdaQueryWrapper<CronJob>()
                .likeRight(CronJob::getName, base));
        assertEquals(3, byName.getTotal());

        IPage<CronJob> enabledOnly = cronJobRepository.pageQuery(1, 10, new LambdaQueryWrapper<CronJob>()
                .likeRight(CronJob::getName, base)
                .eq(CronJob::getEnabled, 1));
        assertEquals(1, enabledOnly.getTotal());

        IPage<CronJob> paged = cronJobRepository.pageQuery(1, 2, new LambdaQueryWrapper<CronJob>()
                .likeRight(CronJob::getName, base)
                .orderByAsc(CronJob::getId));
        assertEquals(3, paged.getTotal());
        assertEquals(2, paged.getRecords().size());
        assertEquals(2, paged.getPages());
    }

    // ============================== cron_job_log ==============================

    @Test
    void updateStatusIfRunningShouldOnlyApplyWhileRunning() {
        CronJob job = insertJob(1, new Date());
        CronJobLog log = insertLog(job, CronJobConstants.STATUS_RUNNING);

        Date end = new Date();
        assertEquals(1, cronJobLogRepository.updateStatusIfRunning(log.getId(),
                CronJobConstants.STATUS_FAILED, "手动停止", end, 123L));
        CronJobLog after = cronJobLogRepository.selectById(log.getId());
        assertEquals(CronJobConstants.STATUS_FAILED, after.getStatus());
        assertEquals("手动停止", after.getMessage());
        assertEquals(123L, after.getCostMs());
        assertNotNull(after.getEndTime());

        // 已非 running：CAS 失效，不会覆盖终态
        assertEquals(0, cronJobLogRepository.updateStatusIfRunning(log.getId(),
                CronJobConstants.STATUS_SUCCEEDED, "late", new Date(), 456L));
        CronJobLog unchanged = cronJobLogRepository.selectById(log.getId());
        assertEquals(CronJobConstants.STATUS_FAILED, unchanged.getStatus());
        assertEquals("手动停止", unchanged.getMessage());
        assertEquals(123L, unchanged.getCostMs());
    }

    @Test
    void updateStatusIfRunningShouldKeepMessageWhenNull() {
        CronJob job = insertJob(1, new Date());
        CronJobLog log = insertLog(job, CronJobConstants.STATUS_RUNNING);

        assertEquals(1, cronJobLogRepository.updateStatusIfRunning(log.getId(),
                CronJobConstants.STATUS_FAILED, null, new Date(), 10L));
        assertNull(cronJobLogRepository.selectById(log.getId()).getMessage());
    }

    @Test
    void updateStatusShouldWriteTerminalState() {
        CronJob job = insertJob(1, new Date());
        CronJobLog log = insertLog(job, CronJobConstants.STATUS_RUNNING);

        cronJobLogRepository.updateStatus(log.getId(), CronJobConstants.STATUS_SUCCEEDED, null, new Date(), 55L);

        CronJobLog after = cronJobLogRepository.selectById(log.getId());
        assertEquals(CronJobConstants.STATUS_SUCCEEDED, after.getStatus());
        assertNull(after.getMessage());
        assertEquals(55L, after.getCostMs());
        assertNotNull(after.getEndTime());
    }

    @Test
    void countRunningShouldExcludeSelfAndOtherJobs() {
        CronJob job = insertJob(1, new Date());
        CronJob other = insertJob(1, new Date());
        CronJobLog mine = insertLog(job, CronJobConstants.STATUS_RUNNING);
        CronJobLog sibling = insertLog(job, CronJobConstants.STATUS_RUNNING);
        insertLog(job, CronJobConstants.STATUS_SUCCEEDED);
        insertLog(other, CronJobConstants.STATUS_RUNNING);

        // 排除自身后，只剩同任务的另一条 running
        assertEquals(1, cronJobLogRepository.countRunning(job.getId(), mine.getId()));
        assertEquals(1, cronJobLogRepository.countRunning(job.getId(), sibling.getId()));
        // 不排除时包含自身
        assertEquals(2, cronJobLogRepository.countRunning(job.getId(), null));
        // 其他任务的 running 不计入
        assertEquals(1, cronJobLogRepository.countRunning(other.getId(), null));
    }

    @Test
    void pageQueryLogShouldFilterByJobAndStatus() {
        CronJob job = insertJob(1, new Date());
        CronJob other = insertJob(1, new Date());
        insertLog(job, CronJobConstants.STATUS_RUNNING);
        insertLog(job, CronJobConstants.STATUS_SUCCEEDED);
        insertLog(job, CronJobConstants.STATUS_FAILED);
        insertLog(other, CronJobConstants.STATUS_RUNNING);

        IPage<CronJobLog> byJob = cronJobLogRepository.pageQuery(1, 10, new LambdaQueryWrapper<CronJobLog>()
                .eq(CronJobLog::getJobId, job.getId()));
        assertEquals(3, byJob.getTotal());

        IPage<CronJobLog> runningOfJob = cronJobLogRepository.pageQuery(1, 10, new LambdaQueryWrapper<CronJobLog>()
                .eq(CronJobLog::getJobId, job.getId())
                .eq(CronJobLog::getStatus, CronJobConstants.STATUS_RUNNING));
        assertEquals(1, runningOfJob.getTotal());
        assertEquals(CronJobConstants.STATUS_RUNNING, runningOfJob.getRecords().get(0).getStatus());

        // 默认按 id 倒序
        IPage<CronJobLog> desc = cronJobLogRepository.pageQuery(1, 10, new LambdaQueryWrapper<CronJobLog>()
                .eq(CronJobLog::getJobId, job.getId())
                .orderByDesc(CronJobLog::getId));
        Long firstId = desc.getRecords().get(0).getId();
        Long lastId = desc.getRecords().get(2).getId();
        assertTrue(firstId > lastId);
    }
}
