package com.seayang.deploy.facade.api;

import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.facade.request.KubernetesClusterCredentialSaveRequest;
import com.seayang.deploy.facade.request.KubernetesClusterCredentialTestRequest;
import com.seayang.deploy.facade.response.KubernetesConnectionTestResponse;
import com.seayang.deploy.facade.response.KubernetesClusterCredentialResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * K8s 集群访问凭证 API（对外的接口契约，由 service 模块实现）
 * <p>
 * 凭证的新增、修改对外是"保存"一个动作（Upsert）；保存前服务端强制探测连接，失败拒绝落库（决策 C3 / C6）。
 * 不提供删除接口（决策 K8）；所有响应不含 token 明文（决策 K6）。
 */
public interface KubernetesClusterCredentialApi {

    /**
     * 凭证列表：所有 type = kubernetes 的集群，附带凭证信息（有 / 无、地址、版本、上次验证时间）
     */
    @GetMapping("/cluster/credential/list")
    Result<List<KubernetesClusterCredentialResponse>> list();

    /**
     * 单个集群的凭证详情；未配置时 configured = false，不抛"不存在"
     */
    @GetMapping("/cluster/credential/detail")
    Result<KubernetesClusterCredentialResponse> detail(@RequestParam("clusterCode") String clusterCode);

    /**
     * 测试连接：只探测、不写库；入参组合见 KubernetesClusterCredentialTestRequest
     */
    @PostMapping("/cluster/credential/test")
    Result<KubernetesConnectionTestResponse> test(@RequestBody KubernetesClusterCredentialTestRequest request);

    /**
     * 保存（Upsert）：内部先探测，失败拒绝落库；token 为空表示沿用库中旧 token
     */
    @PutMapping("/cluster/credential")
    Result<KubernetesClusterCredentialResponse> save(@RequestBody KubernetesClusterCredentialSaveRequest request);
}
