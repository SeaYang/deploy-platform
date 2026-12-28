package com.seayang.deploy.service.controller;

import com.seayang.deploy.common.auth.RequireLogin;
import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.facade.api.KubernetesClusterCredentialApi;
import com.seayang.deploy.facade.request.KubernetesClusterCredentialSaveRequest;
import com.seayang.deploy.facade.request.KubernetesClusterCredentialTestRequest;
import com.seayang.deploy.facade.response.KubernetesConnectionTestResponse;
import com.seayang.deploy.facade.response.KubernetesClusterCredentialResponse;
import com.seayang.deploy.service.service.KubernetesClusterCredentialService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * K8s 集群访问凭证控制器
 * <p>
 * 路径由 facade 的 {@link KubernetesClusterCredentialApi} 统一定义，这里不再加 @RequestMapping 前缀。
 * 类上标注 {@link RequireLogin}：所有凭证接口均需登录态（请求头 {@code x-user-id}），未登录返回 code=401。
 */
@Slf4j
@RestController
@RequireLogin
public class KubernetesClusterCredentialController implements KubernetesClusterCredentialApi {

    @Autowired
    private KubernetesClusterCredentialService kubernetesClusterCredentialService;

    @Override
    public Result<List<KubernetesClusterCredentialResponse>> list() {
        return Result.success(kubernetesClusterCredentialService.list());
    }

    @Override
    public Result<KubernetesClusterCredentialResponse> detail(String clusterCode) {
        return Result.success(kubernetesClusterCredentialService.detail(clusterCode));
    }

    @Override
    public Result<KubernetesConnectionTestResponse> test(KubernetesClusterCredentialTestRequest request) {
        return Result.success(kubernetesClusterCredentialService.test(request));
    }

    @Override
    public Result<KubernetesClusterCredentialResponse> save(KubernetesClusterCredentialSaveRequest request) {
        return Result.success(kubernetesClusterCredentialService.save(request));
    }
}
