package com.seayang.deploy.service.service;

import com.seayang.deploy.facade.request.CronJobCreateRequest;
import com.seayang.deploy.facade.request.CronJobLogQueryRequest;
import com.seayang.deploy.facade.request.CronJobQueryRequest;
import com.seayang.deploy.facade.request.CronJobUpdateRequest;
import com.seayang.deploy.facade.response.CronJobLogResponse;
import com.seayang.deploy.facade.response.CronJobResponse;
import com.seayang.deploy.facade.response.CronPreviewResponse;
import com.seayang.deploy.facade.response.EnumOptionResponse;
import com.seayang.deploy.facade.response.PageResponse;

import java.util.List;

/**
 * 定时任务服务（任务定义 CRUD + 启停 / 手动触发 / 停止 + 执行日志查询）
 */
public interface CronJobService {

    /**
     * 新增任务（校验 CRON 表达式、错过策略、Bean 与方法是否存在）
     */
    CronJobResponse create(CronJobCreateRequest request);

    /**
     * 修改任务（重新计算 next_fire_time 并重置 revision）
     */
    CronJobResponse update(CronJobUpdateRequest request);

    /**
     * 删除任务（逻辑删除）
     */
    void delete(Long id);

    /**
     * 根据主键查询
     */
    CronJobResponse getById(Long id);

    /**
     * 分页查询（name 模糊、enabled 精确）
     */
    PageResponse<CronJobResponse> page(CronJobQueryRequest query);

    /**
     * 启用任务（重新计算 next_fire_time）
     */
    void enable(Long id);

    /**
     * 停用任务（next_fire_time 置空）
     */
    void disable(Long id);

    /**
     * 手动触发任务立即执行一次。
     *
     * @return 本次执行对应的执行日志ID
     */
    Long triggerManually(Long id);

    /**
     * 预览 CRON 表达式：合法性 + 未来几次触发时间
     */
    CronPreviewResponse preview(String cronExpr);

    /**
     * 错过执行策略下拉选项
     */
    List<EnumOptionResponse> listMisfirePolicies();

    /**
     * 停止指定执行日志对应的任务。
     * <p>
     * 会先在数据库层面用 CAS 把状态标记为终态，再尽力通知实际执行任务的实例中断线程
     * （同实例直接调用，跨实例通过 InternalHttpClient 通知）。
     *
     * @return 该记录当时是否处于 running 状态（true 表示确实触发了停止流程）
     */
    boolean stopLog(Long logId);

    /**
     * 根据主键查询执行日志
     */
    CronJobLogResponse getLogById(Long id);

    /**
     * 分页查询执行日志（jobId / status 精确）
     */
    PageResponse<CronJobLogResponse> logPage(CronJobLogQueryRequest query);
}
