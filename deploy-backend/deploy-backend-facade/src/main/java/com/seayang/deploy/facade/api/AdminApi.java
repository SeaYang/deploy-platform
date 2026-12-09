package com.seayang.deploy.facade.api;

import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.facade.response.AdminResponse;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Admin API - 健康检查与应用信息（对外的接口契约，由 service 模块实现）
 */
public interface AdminApi {

    @GetMapping("/admin/health")
    Result<AdminResponse> health();

    @GetMapping("/admin/info")
    Result<AdminResponse> info();
}
