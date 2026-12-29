package com.seayang.deploy.service.controller;

import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.facade.api.CronJobInternalApi;
import com.seayang.deploy.service.scheduler.CronJobScheduler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;

/**
 * 定时任务内部控制器 - 仅供实例间互相调用，不面向前端 / 外部用户
 * <p>
 * 路径由 facade 的 {@link CronJobInternalApi} 统一定义。
 * <b>不要求登录态</b>（不加 {@code @RequireLogin}）：实例间调用没有用户上下文，依赖内网隔离，不对公网暴露。
 */
@Slf4j
@RestController
public class CronJobInternalController implements CronJobInternalApi {

    @Autowired
    private CronJobScheduler cronJobScheduler;

    @Override
    public Result<Boolean> stop(Long logId) {
        return Result.success(cronJobScheduler.stopLocal(logId));
    }
}
