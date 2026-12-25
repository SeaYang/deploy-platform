package com.seayang.deploy.service.controller;

import com.seayang.deploy.common.enums.ClusterTypeEnum;
import com.seayang.deploy.common.enums.EnvEnum;
import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.common.auth.RequireLogin;
import com.seayang.deploy.facade.api.ClusterApi;
import com.seayang.deploy.facade.request.ClusterCreateRequest;
import com.seayang.deploy.facade.request.ClusterQueryRequest;
import com.seayang.deploy.facade.response.ClusterResponse;
import com.seayang.deploy.facade.response.EnumOptionResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.seayang.deploy.service.service.ClusterService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 集群控制器 - 集群基础信息
 * <p>
 * 路径由 facade 的 {@link ClusterApi} 统一定义，这里不再加 @RequestMapping 前缀。
 * 集群只新增、查询（决策 D7），不提供修改与删除接口。
 * <p>
 * 类上标注 {@link RequireLogin}：所有集群接口均需登录态（请求头 {@code x-user-id}），未登录返回 code=401。
 */
@Slf4j
@RestController
@RequireLogin
public class ClusterController implements ClusterApi {

    @Autowired
    private ClusterService clusterService;

    @Override
    public Result<ClusterResponse> create(ClusterCreateRequest request) {
        return Result.success(clusterService.create(request));
    }

    @Override
    public Result<ClusterResponse> get(Long id) {
        return Result.success(clusterService.getById(id));
    }

    @Override
    public Result<ClusterResponse> getByCode(String code) {
        return Result.success(clusterService.getByCode(code));
    }

    @Override
    public Result<PageResponse<ClusterResponse>> page(ClusterQueryRequest query) {
        return Result.success(clusterService.page(query));
    }

    @Override
    public Result<List<ClusterResponse>> options(String type) {
        return Result.success(clusterService.listOptions(type));
    }

    @Override
    public Result<List<EnumOptionResponse>> types() {
        return Result.success(Arrays.stream(ClusterTypeEnum.values())
                .map(e -> EnumOptionResponse.of(e.getCode(), e.getDescription()))
                .collect(Collectors.toList()));
    }

    @Override
    public Result<List<EnumOptionResponse>> envs() {
        return Result.success(Arrays.stream(EnvEnum.values())
                .map(e -> EnumOptionResponse.of(e.getCode(), e.getDescription()))
                .collect(Collectors.toList()));
    }
}
