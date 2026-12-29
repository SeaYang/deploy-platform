package com.seayang.deploy.service.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seayang.deploy.common.constants.CommonConstants;
import com.seayang.deploy.common.constants.CronJobConstants;
import com.seayang.deploy.common.enums.MisfirePolicyEnum;
import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.common.util.CronUtils;
import com.seayang.deploy.common.util.IpUtils;
import com.seayang.deploy.common.util.ValidationUtil;
import com.seayang.deploy.dao.entity.CronJob;
import com.seayang.deploy.dao.entity.CronJobLog;
import com.seayang.deploy.dao.repository.CronJobLogRepository;
import com.seayang.deploy.dao.repository.CronJobRepository;
import com.seayang.deploy.facade.request.CronJobCreateRequest;
import com.seayang.deploy.facade.request.CronJobLogQueryRequest;
import com.seayang.deploy.facade.request.CronJobQueryRequest;
import com.seayang.deploy.facade.request.CronJobUpdateRequest;
import com.seayang.deploy.facade.response.CronJobLogResponse;
import com.seayang.deploy.facade.response.CronJobResponse;
import com.seayang.deploy.facade.response.CronPreviewResponse;
import com.seayang.deploy.facade.response.EnumOptionResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.seayang.deploy.service.remote.InternalHttpClient;
import com.seayang.deploy.service.scheduler.CronJobScheduler;
import com.seayang.deploy.service.service.CronJobService;
import com.seayang.deploy.service.util.JobInvokeUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 定时任务服务实现
 */
@Slf4j
@Service
public class CronJobServiceImpl implements CronJobService {

    /** 预览时展示的未来触发次数 */
    private static final int PREVIEW_UPCOMING_COUNT = 5;

    /** 预览向后计算的最大跨度，防止极密集表达式（如每秒）计算过多轮 */
    private static final Duration PREVIEW_MAX_SPAN = Duration.ofDays(366);

    /** 手动触发时无法算出下次执行时间（理论上不会发生，cronExpr 已在创建 / 编辑时校验）时的执行锁租约兜底 */
    private static final long MANUAL_TRIGGER_LOCK_FLOOR_MS = 120_000L;

    private static final int ENABLED_ON = 1;

    private static final int ENABLED_OFF = 0;

    private static final int CONCURRENT_FORBID = 0;

    @Autowired
    private CronJobRepository cronJobRepository;

    @Autowired
    private CronJobLogRepository cronJobLogRepository;

    @Autowired
    private CronJobScheduler cronJobScheduler;

    @Autowired
    private InternalHttpClient internalHttpClient;

    @Autowired
    private ApplicationContext applicationContext;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CronJobResponse create(CronJobCreateRequest request) {
        String name = validateName(request.getName());
        String beanName = validateBeanName(request.getBeanName());
        String methodName = validateMethodName(request.getMethodName());
        String methodParams = validateMethodParams(request.getMethodParams());
        String cronExpr = validateCronExpr(request.getCronExpr());
        String misfirePolicy = validateMisfirePolicy(request.getMisfirePolicy());
        Integer concurrent = normalizeConcurrent(request.getConcurrent());
        validateBeanMethod(beanName, methodName, methodParams);

        int enabled = normalizeEnabled(request.getEnabled());

        CronJob job = new CronJob();
        job.setName(name);
        job.setBeanName(beanName);
        job.setMethodName(methodName);
        job.setMethodParams(methodParams);
        job.setCronExpr(cronExpr);
        job.setEnabled(enabled);
        job.setMisfirePolicy(misfirePolicy);
        job.setConcurrent(concurrent);
        job.setNextFireTime(enabled == ENABLED_ON ? CronUtils.getNextExecution(cronExpr) : null);
        job.setRevision(0);
        cronJobRepository.insert(job);
        log.info("新建定时任务成功: id={}, name={}", job.getId(), job.getName());
        return toResponse(cronJobRepository.selectById(job.getId()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CronJobResponse update(CronJobUpdateRequest request) {
        if (request.getId() == null) {
            throw new BusinessException(CronJobConstants.MSG_JOB_ID_REQUIRED);
        }
        CronJob existing = cronJobRepository.selectById(request.getId());
        if (existing == null) {
            throw new BusinessException(CronJobConstants.MSG_JOB_NOT_EXIST);
        }

        String name = validateName(request.getName());
        String beanName = validateBeanName(request.getBeanName());
        String methodName = validateMethodName(request.getMethodName());
        String methodParams = validateMethodParams(request.getMethodParams());
        String cronExpr = validateCronExpr(request.getCronExpr());
        String misfirePolicy = validateMisfirePolicy(request.getMisfirePolicy());
        Integer concurrent = normalizeConcurrent(request.getConcurrent());
        validateBeanMethod(beanName, methodName, methodParams);

        CronJob job = new CronJob();
        job.setId(request.getId());
        job.setName(name);
        job.setBeanName(beanName);
        job.setMethodName(methodName);
        job.setMethodParams(methodParams);
        job.setCronExpr(cronExpr);
        job.setMisfirePolicy(misfirePolicy);
        job.setConcurrent(concurrent);
        // 编辑后重新计算下次触发时间（停用任务保持为 null）；revision 一并重置为 0（见 CronJobRepository#updateDefinition）
        job.setNextFireTime(existing.getEnabled() == ENABLED_ON ? CronUtils.getNextExecution(cronExpr) : null);
        cronJobRepository.updateDefinition(job);
        log.info("编辑定时任务成功: id={}, name={}", job.getId(), job.getName());
        return toResponse(cronJobRepository.selectById(job.getId()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        CronJob existing = requireJob(id);
        cronJobRepository.deleteById(id);
        log.info("删除定时任务成功: id={}, name={}", id, existing.getName());
    }

    @Override
    public CronJobResponse getById(Long id) {
        return toResponse(requireJob(id));
    }

    @Override
    public PageResponse<CronJobResponse> page(CronJobQueryRequest query) {
        long pageNum = query.getPageNum() == null ? CommonConstants.DEFAULT_PAGE_NUM : query.getPageNum();
        long pageSize = query.getPageSize() == null ? CommonConstants.DEFAULT_PAGE_SIZE : query.getPageSize();

        String name = ValidationUtil.normalizeNullable(query.getName());
        Integer enabled = query.getEnabled();

        LambdaQueryWrapper<CronJob> wrapper = new LambdaQueryWrapper<CronJob>()
                .like(name != null, CronJob::getName, name)
                .eq(enabled != null, CronJob::getEnabled, enabled)
                .orderByAsc(CronJob::getId);
        IPage<CronJob> pageResult = cronJobRepository.pageQuery(pageNum, pageSize, wrapper);

        List<CronJobResponse> records = pageResult.getRecords().stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
        return PageResponse.of(records, pageResult.getTotal(), pageResult.getCurrent(),
                pageResult.getSize(), pageResult.getPages());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void enable(Long id) {
        CronJob job = requireJob(id);
        if (job.getEnabled() != null && job.getEnabled() == ENABLED_ON) {
            throw new BusinessException(String.format(CronJobConstants.MSG_JOB_ALREADY_IN_STATE, "启用"));
        }
        cronJobRepository.updateEnabled(id, ENABLED_ON, CronUtils.getNextExecution(job.getCronExpr()));
        log.info("启用定时任务: id={}, name={}", id, job.getName());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void disable(Long id) {
        CronJob job = requireJob(id);
        if (job.getEnabled() == null || job.getEnabled() == ENABLED_OFF) {
            throw new BusinessException(String.format(CronJobConstants.MSG_JOB_ALREADY_IN_STATE, "停用"));
        }
        cronJobRepository.updateEnabled(id, ENABLED_OFF, null);
        log.info("停用定时任务: id={}, name={}", id, job.getName());
    }

    @Override
    public Long triggerManually(Long id) {
        CronJob job = requireJob(id);
        // 手动触发不受 enabled 约束：停用的任务也可以手动跑一次
        Date nextFireTime = CronUtils.getNextExecution(job.getCronExpr());
        if (nextFireTime == null) {
            nextFireTime = new Date(System.currentTimeMillis() + MANUAL_TRIGGER_LOCK_FLOOR_MS);
        }
        Long logId = cronJobScheduler.submitExecution(job, nextFireTime);
        log.info("手动触发定时任务: id={}, name={}, logId={}", id, job.getName(), logId);
        return logId;
    }

    @Override
    public CronPreviewResponse preview(String cronExpr) {
        if (!CronUtils.isValid(cronExpr)) {
            return CronPreviewResponse.invalid();
        }
        CronPreviewResponse response = new CronPreviewResponse();
        response.setValid(true);
        List<Date> upcoming = new ArrayList<>();
        Date cursor = new Date();
        Instant deadline = Instant.now().plus(PREVIEW_MAX_SPAN);
        for (int i = 0; i < PREVIEW_UPCOMING_COUNT; i++) {
            Date next = CronUtils.getNextExecution(cronExpr, cursor);
            if (next == null || next.toInstant().isAfter(deadline)) {
                break;
            }
            upcoming.add(next);
            cursor = next;
        }
        response.setUpcomingFireTimes(upcoming);
        response.setNextFireTime(upcoming.isEmpty() ? null : upcoming.get(0));
        return response;
    }

    @Override
    public List<EnumOptionResponse> listMisfirePolicies() {
        return Arrays.stream(MisfirePolicyEnum.values())
                .map(e -> EnumOptionResponse.of(e.getCode(), e.getDescription()))
                .collect(Collectors.toList());
    }

    @Override
    public boolean stopLog(Long logId) {
        CronJobLog jobLog = cronJobLogRepository.selectById(logId);
        if (jobLog == null || !CronJobConstants.STATUS_RUNNING.equals(jobLog.getStatus())) {
            return false;
        }

        // 先 CAS 标记终态：无论后续本地 / 远程停止是否成功，DB 状态都能立即正确反映"已停止"
        long costMs = System.currentTimeMillis() - jobLog.getStartTime().getTime();
        cronJobLogRepository.updateStatusIfRunning(logId, CronJobConstants.STATUS_FAILED,
                CronJobConstants.LOG_MSG_MANUAL_STOPPED, new Date(), costMs);

        String targetIp = jobLog.getInstanceIp();
        String localIp = IpUtils.getLocalIp();
        if (Objects.equals(targetIp, localIp)) {
            cronJobScheduler.stopLocal(logId);
        } else if (targetIp != null && !targetIp.isBlank()) {
            try {
                internalHttpClient.notifyStop(targetIp, logId);
            } catch (Exception e) {
                log.warn("通知远程实例[{}]停止任务[logId={}]失败: {}", targetIp, logId, e.getMessage());
            }
        }
        return true;
    }

    @Override
    public CronJobLogResponse getLogById(Long id) {
        CronJobLog jobLog = cronJobLogRepository.selectById(id);
        if (jobLog == null) {
            throw new BusinessException(CronJobConstants.MSG_LOG_NOT_EXIST);
        }
        return toLogResponse(jobLog);
    }

    @Override
    public PageResponse<CronJobLogResponse> logPage(CronJobLogQueryRequest query) {
        long pageNum = query.getPageNum() == null ? CommonConstants.DEFAULT_PAGE_NUM : query.getPageNum();
        long pageSize = query.getPageSize() == null ? CommonConstants.DEFAULT_PAGE_SIZE : query.getPageSize();

        String status = ValidationUtil.normalizeNullable(query.getStatus());
        Long jobId = query.getJobId();

        LambdaQueryWrapper<CronJobLog> wrapper = new LambdaQueryWrapper<CronJobLog>()
                .eq(jobId != null, CronJobLog::getJobId, jobId)
                .eq(status != null, CronJobLog::getStatus, status)
                .orderByDesc(CronJobLog::getId);
        IPage<CronJobLog> pageResult = cronJobLogRepository.pageQuery(pageNum, pageSize, wrapper);

        List<CronJobLogResponse> records = pageResult.getRecords().stream()
                .map(this::toLogResponse)
                .collect(Collectors.toList());
        return PageResponse.of(records, pageResult.getTotal(), pageResult.getCurrent(),
                pageResult.getSize(), pageResult.getPages());
    }

    // ============================== 校验辅助方法 ==============================

    private CronJob requireJob(Long id) {
        if (id == null) {
            throw new BusinessException(CronJobConstants.MSG_JOB_ID_REQUIRED);
        }
        CronJob job = cronJobRepository.selectById(id);
        if (job == null) {
            throw new BusinessException(CronJobConstants.MSG_JOB_NOT_EXIST);
        }
        return job;
    }

    private String validateName(String name) {
        String value = ValidationUtil.requireText(name, CronJobConstants.MSG_NAME_REQUIRED);
        ValidationUtil.checkMaxLength(value, CronJobConstants.NAME_MAX_LENGTH, CronJobConstants.MSG_NAME_TOO_LONG);
        return value;
    }

    private String validateBeanName(String beanName) {
        String value = ValidationUtil.requireText(beanName, CronJobConstants.MSG_BEAN_NAME_REQUIRED);
        ValidationUtil.checkMaxLength(value, CronJobConstants.BEAN_NAME_MAX_LENGTH, CronJobConstants.MSG_BEAN_NAME_TOO_LONG);
        return value;
    }

    private String validateMethodName(String methodName) {
        String value = ValidationUtil.requireText(methodName, CronJobConstants.MSG_METHOD_NAME_REQUIRED);
        ValidationUtil.checkMaxLength(value, CronJobConstants.METHOD_NAME_MAX_LENGTH, CronJobConstants.MSG_METHOD_NAME_TOO_LONG);
        return value;
    }

    /** 可空字段：空串转 null；非空时长度与 JSON 数组格式都要校验 */
    private String validateMethodParams(String methodParams) {
        String value = ValidationUtil.normalizeNullable(methodParams);
        if (value == null) {
            return null;
        }
        ValidationUtil.checkMaxLength(value, CronJobConstants.METHOD_PARAMS_MAX_LENGTH, CronJobConstants.MSG_METHOD_PARAMS_TOO_LONG);
        try {
            JobInvokeUtil.validateParamsFormat(value);
        } catch (IllegalStateException e) {
            throw new BusinessException(String.format(CronJobConstants.MSG_METHOD_PARAMS_INVALID, value));
        }
        return value;
    }

    private String validateCronExpr(String cronExpr) {
        String value = ValidationUtil.requireText(cronExpr, CronJobConstants.MSG_CRON_EXPR_REQUIRED);
        ValidationUtil.checkMaxLength(value, CronJobConstants.CRON_EXPR_MAX_LENGTH, CronJobConstants.MSG_CRON_EXPR_TOO_LONG);
        if (!CronUtils.isValid(value)) {
            throw new BusinessException(String.format(CronJobConstants.MSG_CRON_EXPR_INVALID, value));
        }
        return value;
    }

    private String validateMisfirePolicy(String misfirePolicy) {
        String value = ValidationUtil.normalizeNullable(misfirePolicy);
        if (value == null) {
            return MisfirePolicyEnum.FIRE_NOW.getCode();
        }
        if (!MisfirePolicyEnum.isValidCode(value)) {
            throw new BusinessException(String.format(CronJobConstants.MSG_MISFIRE_POLICY_INVALID, value));
        }
        return value;
    }

    private int normalizeEnabled(Integer enabled) {
        return enabled == null ? ENABLED_ON : enabled;
    }

    private int normalizeConcurrent(Integer concurrent) {
        return concurrent == null ? CONCURRENT_FORBID : concurrent;
    }

    private void validateBeanMethod(String beanName, String methodName, String methodParams) {
        try {
            JobInvokeUtil.validateBeanMethod(applicationContext, beanName, methodName, methodParams);
        } catch (IllegalStateException e) {
            throw new BusinessException(String.format(CronJobConstants.MSG_BEAN_METHOD_INVALID, e.getMessage()));
        }
    }

    // ============================== 转换方法 ==============================

    private CronJobResponse toResponse(CronJob job) {
        if (job == null) {
            return null;
        }
        CronJobResponse response = new CronJobResponse();
        BeanUtils.copyProperties(job, response);
        return response;
    }

    private CronJobLogResponse toLogResponse(CronJobLog jobLog) {
        if (jobLog == null) {
            return null;
        }
        CronJobLogResponse response = new CronJobLogResponse();
        BeanUtils.copyProperties(jobLog, response);
        return response;
    }
}
