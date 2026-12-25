package com.seayang.deploy.facade.api;

import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.facade.request.AppKubernetesClusterCreateRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterQueryRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterUpdateRequest;
import com.seayang.deploy.facade.response.AppKubernetesClusterResponse;
import com.seayang.deploy.facade.response.PageResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 应用-K8s 集群关联 API - 部署规格（对外的接口契约，由 service 模块实现）
 * <p>
 * 关联关系支持增删改查（决策 D8）：修改只影响之后创建的发布单；解除为逻辑删除（决策 R5）。
 */
public interface AppKubernetesClusterApi {

    /**
     * 新增关联（绑定应用与 K8s 集群，并记录部署规格）
     */
    @PostMapping("/app-kubernetes-cluster")
    Result<AppKubernetesClusterResponse> create(@RequestBody AppKubernetesClusterCreateRequest request);

    /**
     * 修改部署规格（app_name / cluster_code 不可修改）
     */
    @PutMapping("/app-kubernetes-cluster")
    Result<AppKubernetesClusterResponse> update(@RequestBody AppKubernetesClusterUpdateRequest request);

    /**
     * 解除关联（逻辑删除）
     */
    @DeleteMapping("/app-kubernetes-cluster/{id}")
    Result<Void> delete(@PathVariable("id") Long id);

    /**
     * 根据主键查询关联详情
     */
    @GetMapping("/app-kubernetes-cluster/{id}")
    Result<AppKubernetesClusterResponse> get(@PathVariable("id") Long id);

    /**
     * 分页查询关联（支持 appName / clusterCode / env 精确匹配）
     */
    @GetMapping("/app-kubernetes-cluster/page")
    Result<PageResponse<AppKubernetesClusterResponse>> page(AppKubernetesClusterQueryRequest query);

    /**
     * 查询某应用部署在哪些 K8s 集群（正向查询，附带各集群 env / type）
     */
    @GetMapping("/app-kubernetes-cluster/list")
    Result<List<AppKubernetesClusterResponse>> listByAppName(@RequestParam("appName") String appName);

    /**
     * 查询某集群上有哪些应用（反向查询，用于集群详情）
     */
    @GetMapping("/app-kubernetes-cluster/list-by-cluster")
    Result<List<AppKubernetesClusterResponse>> listByClusterCode(@RequestParam("clusterCode") String clusterCode);
}
