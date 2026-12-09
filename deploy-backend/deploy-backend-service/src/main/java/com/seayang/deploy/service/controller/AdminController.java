package com.seayang.deploy.service.controller;

import com.seayang.deploy.common.constants.CommonConstants;
import com.seayang.deploy.facade.api.AdminApi;
import com.seayang.deploy.facade.response.AdminResponse;
import com.seayang.deploy.common.result.Result;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin 控制器 - 健康检查与应用信息
 * <p>
 * 路径由 facade 的 {@link AdminApi} 统一定义，这里不再加 @RequestMapping 前缀。
 */
@RestController
public class AdminController implements AdminApi {

    @Override
    public Result<AdminResponse> health() {
        return Result.success(build("UP"));
    }

    @Override
    public Result<AdminResponse> info() {
        return Result.success(build("RUNNING"));
    }

    private AdminResponse build(String status) {
        AdminResponse response = new AdminResponse();
        response.setAppId(CommonConstants.APP_ID);
        response.setStatus(status);
        response.setVersion(CommonConstants.APP_VERSION);
        response.setTimestamp(System.currentTimeMillis());
        return response;
    }
}
