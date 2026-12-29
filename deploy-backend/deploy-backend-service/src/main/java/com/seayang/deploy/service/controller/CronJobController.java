package com.seayang.deploy.service.controller;

import com.seayang.deploy.common.auth.RequireLogin;
import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.facade.api.CronJobApi;
import com.seayang.deploy.facade.request.CronJobCreateRequest;
import com.seayang.deploy.facade.request.CronJobLogQueryRequest;
import com.seayang.deploy.facade.request.CronJobQueryRequest;
import com.seayang.deploy.facade.request.CronJobUpdateRequest;
import com.seayang.deploy.facade.response.CronJobLogResponse;
import com.seayang.deploy.facade.response.CronJobResponse;
import com.seayang.deploy.facade.response.CronPreviewResponse;
import com.seayang.deploy.facade.response.EnumOptionResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.seayang.deploy.service.service.CronJobService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 定时任务控制器 - 任务定义管理与执行日志
 * <p>
 * 路径由 facade 的 {@link CronJobApi} 统一定义，这里不再加 @RequestMapping 前缀。
 * 类上标注 {@link RequireLogin}：所有定时任务接口均需登录态（请求头 {@code x-user-id}）。
 */
@Slf4j
@RestController
@RequireLogin
public class CronJobController implements CronJobApi {

    @Autowired
    private CronJobService cronJobService;

    @Override
    public Result<CronJobResponse> create(CronJobCreateRequest request) {
        return Result.success(cronJobService.create(request));
    }

    @Override
    public Result<CronJobResponse> update(CronJobUpdateRequest request) {
        return Result.success(cronJobService.update(request));
    }

    @Override
    public Result<Void> delete(Long id) {
        cronJobService.delete(id);
        return Result.success();
    }

    @Override
    public Result<CronJobResponse> get(Long id) {
        return Result.success(cronJobService.getById(id));
    }

    @Override
    public Result<PageResponse<CronJobResponse>> page(CronJobQueryRequest query) {
        return Result.success(cronJobService.page(query));
    }

    @Override
    public Result<Void> enable(Long id) {
        cronJobService.enable(id);
        return Result.success();
    }

    @Override
    public Result<Void> disable(Long id) {
        cronJobService.disable(id);
        return Result.success();
    }

    @Override
    public Result<Long> trigger(Long id) {
        return Result.success(cronJobService.triggerManually(id));
    }

    @Override
    public Result<CronPreviewResponse> preview(String cronExpr) {
        return Result.success(cronJobService.preview(cronExpr));
    }

    @Override
    public Result<List<EnumOptionResponse>> misfirePolicies() {
        return Result.success(cronJobService.listMisfirePolicies());
    }

    @Override
    public Result<PageResponse<CronJobLogResponse>> logPage(CronJobLogQueryRequest query) {
        return Result.success(cronJobService.logPage(query));
    }

    @Override
    public Result<CronJobLogResponse> getLog(Long id) {
        return Result.success(cronJobService.getLogById(id));
    }

    @Override
    public Result<Boolean> stopLog(Long id) {
        return Result.success(cronJobService.stopLog(id));
    }
}
