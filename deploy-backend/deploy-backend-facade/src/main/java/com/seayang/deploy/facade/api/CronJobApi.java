package com.seayang.deploy.facade.api;

import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.facade.request.CronJobCreateRequest;
import com.seayang.deploy.facade.request.CronJobLogQueryRequest;
import com.seayang.deploy.facade.request.CronJobQueryRequest;
import com.seayang.deploy.facade.request.CronJobUpdateRequest;
import com.seayang.deploy.facade.response.CronJobLogResponse;
import com.seayang.deploy.facade.response.CronJobResponse;
import com.seayang.deploy.facade.response.CronPreviewResponse;
import com.seayang.deploy.facade.response.EnumOptionResponse;
import com.seayang.deploy.facade.response.PageResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 定时任务 API - 任务定义管理与执行日志（对外的接口契约，由 service 模块实现）
 * <p>
 * 全部接口均需登录态（请求头 {@code x-user-id}）。
 */
public interface CronJobApi {

    /**
     * 新增定时任务
     */
    @PostMapping("/cron-job")
    Result<CronJobResponse> create(@RequestBody CronJobCreateRequest request);

    /**
     * 修改定时任务（不含启用状态）
     */
    @PutMapping("/cron-job")
    Result<CronJobResponse> update(@RequestBody CronJobUpdateRequest request);

    /**
     * 删除定时任务（逻辑删除）
     */
    @DeleteMapping("/cron-job/{id}")
    Result<Void> delete(@PathVariable("id") Long id);

    /**
     * 根据主键查询任务
     */
    @GetMapping("/cron-job/{id}")
    Result<CronJobResponse> get(@PathVariable("id") Long id);

    /**
     * 分页查询任务（name 模糊、enabled 精确）
     */
    @GetMapping("/cron-job/page")
    Result<PageResponse<CronJobResponse>> page(CronJobQueryRequest query);

    /**
     * 启用任务（重新计算 next_fire_time）
     */
    @PutMapping("/cron-job/{id}/enable")
    Result<Void> enable(@PathVariable("id") Long id);

    /**
     * 停用任务（next_fire_time 置空，调度器不再扫描到它）
     */
    @PutMapping("/cron-job/{id}/disable")
    Result<Void> disable(@PathVariable("id") Long id);

    /**
     * 手动触发一次任务立即执行
     *
     * @return 本次执行对应的执行日志 ID
     */
    @PostMapping("/cron-job/{id}/trigger")
    Result<Long> trigger(@PathVariable("id") Long id);

    /**
     * 预览 CRON 表达式（合法性 + 未来几次触发时间），供新增 / 编辑页面实时展示
     */
    @GetMapping("/cron-job/preview")
    Result<CronPreviewResponse> preview(@RequestParam("cronExpr") String cronExpr);

    /**
     * 错过执行策略下拉选项
     */
    @GetMapping("/cron-job/misfire-policies")
    Result<List<EnumOptionResponse>> misfirePolicies();

    /**
     * 分页查询执行日志（jobId / status 精确）
     */
    @GetMapping("/cron-job/log/page")
    Result<PageResponse<CronJobLogResponse>> logPage(CronJobLogQueryRequest query);

    /**
     * 根据主键查询执行日志
     */
    @GetMapping("/cron-job/log/{id}")
    Result<CronJobLogResponse> getLog(@PathVariable("id") Long id);

    /**
     * 停止执行中的任务（按执行日志 ID）
     *
     * @return 该记录当时是否处于 running 状态（true 表示确实触发了停止流程）
     */
    @PostMapping("/cron-job/log/{id}/stop")
    Result<Boolean> stopLog(@PathVariable("id") Long id);
}
