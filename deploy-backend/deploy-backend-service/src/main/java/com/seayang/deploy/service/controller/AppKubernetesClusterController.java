package com.seayang.deploy.service.controller;

import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.common.auth.RequireLogin;
import com.seayang.deploy.facade.api.AppKubernetesClusterApi;
import com.seayang.deploy.facade.request.AppKubernetesClusterCreateRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterQueryRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterUpdateRequest;
import com.seayang.deploy.facade.response.AppKubernetesClusterResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.seayang.deploy.service.service.AppKubernetesClusterService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 应用-K8s 集群关联控制器 - 部署规格
 * <p>
 * 路径由 facade 的 {@link AppKubernetesClusterApi} 统一定义，这里不再加 @RequestMapping 前缀。
 * <p>
 * 类上标注 {@link RequireLogin}：所有部署规格接口均需登录态（请求头 {@code x-user-id}），未登录返回 code=401。
 */
@Slf4j
@RestController
@RequireLogin
public class AppKubernetesClusterController implements AppKubernetesClusterApi {

    @Autowired
    private AppKubernetesClusterService appKubernetesClusterService;

    @Override
    public Result<AppKubernetesClusterResponse> create(AppKubernetesClusterCreateRequest request) {
        return Result.success(appKubernetesClusterService.create(request));
    }

    @Override
    public Result<AppKubernetesClusterResponse> update(AppKubernetesClusterUpdateRequest request) {
        return Result.success(appKubernetesClusterService.update(request));
    }

    @Override
    public Result<Void> delete(Long id) {
        appKubernetesClusterService.deleteById(id);
        return Result.success();
    }

    @Override
    public Result<AppKubernetesClusterResponse> get(Long id) {
        return Result.success(appKubernetesClusterService.getById(id));
    }

    @Override
    public Result<PageResponse<AppKubernetesClusterResponse>> page(AppKubernetesClusterQueryRequest query) {
        return Result.success(appKubernetesClusterService.page(query));
    }

    @Override
    public Result<List<AppKubernetesClusterResponse>> listByAppName(String appName) {
        return Result.success(appKubernetesClusterService.listByAppName(appName));
    }

    @Override
    public Result<List<AppKubernetesClusterResponse>> listByClusterCode(String clusterCode) {
        return Result.success(appKubernetesClusterService.listByClusterCode(clusterCode));
    }
}
