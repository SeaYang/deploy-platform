package com.seayang.deploy.service.controller;

import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.common.auth.RequireLogin;
import com.seayang.deploy.common.enums.ProgrammingLanguageEnum;
import com.seayang.deploy.facade.api.AppApi;
import com.seayang.deploy.facade.request.AppCreateRequest;
import com.seayang.deploy.facade.request.AppQueryRequest;
import com.seayang.deploy.facade.response.AppResponse;
import com.seayang.deploy.facade.response.EnumOptionResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.seayang.deploy.service.service.AppService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 应用控制器 - 应用基础信息
 * <p>
 * 路径由 facade 的 {@link AppApi} 统一定义，这里不再加 @RequestMapping 前缀。
 * 应用只新增、查询（决策 D7），不提供修改与删除接口。
 * <p>
 * 类上标注 {@link RequireLogin}：所有应用接口均需登录态（请求头 {@code x-user-id}），未登录返回 code=401。
 */
@Slf4j
@RestController
@RequireLogin
public class AppController implements AppApi {

    @Autowired
    private AppService appService;

    @Override
    public Result<AppResponse> create(AppCreateRequest request) {
        return Result.success(appService.create(request));
    }

    @Override
    public Result<AppResponse> get(Long id) {
        return Result.success(appService.getById(id));
    }

    @Override
    public Result<AppResponse> getByAppName(String appName) {
        return Result.success(appService.getByAppName(appName));
    }

    @Override
    public Result<PageResponse<AppResponse>> page(AppQueryRequest query) {
        return Result.success(appService.page(query));
    }

    @Override
    public Result<List<AppResponse>> options() {
        return Result.success(appService.listOptions());
    }

    @Override
    public Result<List<EnumOptionResponse>> languages() {
        return Result.success(Arrays.stream(ProgrammingLanguageEnum.values())
                .map(e -> EnumOptionResponse.of(e.getCode(), e.getDescription()))
                .collect(Collectors.toList()));
    }
}
