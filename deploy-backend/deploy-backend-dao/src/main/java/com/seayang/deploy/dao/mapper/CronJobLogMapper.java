package com.seayang.deploy.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seayang.deploy.dao.entity.CronJobLog;
import org.apache.ibatis.annotations.Param;

import java.util.Date;

/**
 * 定时任务执行日志 Mapper
 */
public interface CronJobLogMapper extends BaseMapper<CronJobLog> {

    /**
     * CAS 更新：仅当当前状态仍是 running 时才生效，避免"手动停止"与"任务线程自然结束"两条路径互相覆盖终态。
     *
     * @param id      日志 ID
     * @param status  目标状态
     * @param message 结果信息，可为 null（null 时不覆盖原值）
     * @param endTime 结束时间
     * @param costMs  执行耗时（毫秒）
     * @return 受影响行数，0 表示当前记录已不是 running 状态（已被其他路径写过终态）
     */
    int updateStatusIfRunning(@Param("id") Long id,
                              @Param("status") String status,
                              @Param("message") String message,
                              @Param("endTime") Date endTime,
                              @Param("costMs") Long costMs);

    /**
     * 统计某任务当前处于 running 状态的执行记录数（排除自身，用于禁止并发校验）。
     *
     * @param jobId     任务 ID
     * @param excludeId 需要排除的日志 ID（通常为当前这次执行的日志），可为 null
     * @return running 记录数
     */
    long countRunning(@Param("jobId") Long jobId, @Param("excludeId") Long excludeId);
}
