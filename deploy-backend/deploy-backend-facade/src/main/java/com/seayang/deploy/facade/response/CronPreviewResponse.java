package com.seayang.deploy.facade.response;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * CRON 表达式预览响应（新增 / 编辑时实时展示下次触发时间）
 */
@Data
public class CronPreviewResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * CRON 表达式是否合法
     */
    private Boolean valid;

    /**
     * 下一次触发时间；表达式非法或不存在下一次时为 null
     */
    private Date nextFireTime;

    /**
     * 从下一次起的若干次触发时间（供前端展示"未来 N 次"），便于确认表达式语义；非法时为空列表
     */
    private List<Date> upcomingFireTimes;

    public static CronPreviewResponse invalid() {
        CronPreviewResponse response = new CronPreviewResponse();
        response.setValid(false);
        response.setUpcomingFireTimes(List.of());
        return response;
    }
}
