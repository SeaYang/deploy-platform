package com.seayang.deploy.facade.response;

import lombok.Data;

/**
 * Admin 健康检查 / 应用信息响应
 */
@Data
public class AdminResponse {

    /** 应用 ID */
    private String appId;

    /** 应用状态：UP / RUNNING */
    private String status;

    /** 应用版本 */
    private String version;

    /** 服务时间戳（毫秒） */
    private long timestamp;
}
