package com.seayang.deploy.facade.api;

import com.seayang.deploy.common.result.Result;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 定时任务内部 API - 仅供实例间互相调用，不面向前端 / 外部用户（由 service 模块实现）
 * <p>
 * <b>暂不鉴权</b>：依赖内网隔离，不对公网暴露；若未来暴露到公网，需补充调用方白名单或签名校验。
 */
public interface CronJobInternalApi {

    /**
     * 停止本实例正在执行的、指定执行日志对应的任务
     *
     * @return 本实例是否存在该执行中的 Future 并已发出中断
     */
    @PostMapping("/internal/cron-job/stop/{logId}")
    Result<Boolean> stop(@PathVariable("logId") Long logId);
}
