package com.seayang.deploy.dao.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.seayang.deploy.dao.entity.CronJobLog;
import com.seayang.deploy.dao.mapper.CronJobLogMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.util.Date;

/**
 * 定时任务执行日志 Repository（瘦封装，MP wrapper 查询自动追加逻辑删除条件）
 */
@Repository
public class CronJobLogRepository {

    @Autowired
    private CronJobLogMapper cronJobLogMapper;

    /**
     * 根据主键查询（仅未删除）
     */
    public CronJobLog selectById(Long id) {
        return cronJobLogMapper.selectById(id);
    }

    /**
     * 新增
     */
    public int insert(CronJobLog entity) {
        return cronJobLogMapper.insert(entity);
    }

    /**
     * 非 CAS 更新：仅供执行线程自己写终态（正常结束/异常/并发拒绝/未获锁）时使用，
     * 调用方需保证不存在与"手动停止"路径并发覆盖的风险（该场景走 {@link #updateStatusIfRunning}）。
     */
    public int updateStatus(Long id, String status, String message, Date endTime, Long costMs) {
        return cronJobLogMapper.update(null, new LambdaUpdateWrapper<CronJobLog>()
                .eq(CronJobLog::getId, id)
                .set(CronJobLog::getStatus, status)
                .set(message != null, CronJobLog::getMessage, message)
                .set(CronJobLog::getEndTime, endTime)
                .set(CronJobLog::getCostMs, costMs));
    }

    /**
     * CAS 更新：仅当当前仍是 running 才生效，用于"手动停止"与"被中断"路径，避免覆盖任务线程自然结束时已写入的终态。
     */
    public int updateStatusIfRunning(Long id, String status, String message, Date endTime, Long costMs) {
        return cronJobLogMapper.updateStatusIfRunning(id, status, message, endTime, costMs);
    }

    /**
     * 统计某任务处于 running 状态的其他执行记录数（用于禁止并发校验）
     */
    public long countRunning(Long jobId, Long excludeId) {
        return cronJobLogMapper.countRunning(jobId, excludeId);
    }

    /**
     * 分页查询（wrapper 由调用方构造）
     */
    public IPage<CronJobLog> pageQuery(long pageNum, long pageSize, LambdaQueryWrapper<CronJobLog> wrapper) {
        return cronJobLogMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }
}
