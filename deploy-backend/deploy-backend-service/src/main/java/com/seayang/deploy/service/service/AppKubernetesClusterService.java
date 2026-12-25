package com.seayang.deploy.service.service;

import com.seayang.deploy.facade.request.AppKubernetesClusterCreateRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterQueryRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterUpdateRequest;
import com.seayang.deploy.facade.response.AppKubernetesClusterResponse;
import com.seayang.deploy.facade.response.PageResponse;

import java.util.List;

/**
 * 应用-K8s 集群关联服务（部署规格增删改查，决策 D8）
 */
public interface AppKubernetesClusterService {

    /**
     * 新增关联：校验 app 存在、cluster 存在且为 kubernetes、(app_name, cluster_code) 唯一
     */
    AppKubernetesClusterResponse create(AppKubernetesClusterCreateRequest request);

    /**
     * 修改部署规格（业务键不可改；只影响之后创建的发布单）
     */
    AppKubernetesClusterResponse update(AppKubernetesClusterUpdateRequest request);

    /**
     * 解除关联（逻辑删除，解绑后可重新绑定）
     */
    void deleteById(Long id);

    /**
     * 根据主键查询（附带所属集群 env / type）
     */
    AppKubernetesClusterResponse getById(Long id);

    /**
     * 分页查询（appName / clusterCode / env 精确匹配，JOIN 的 cluster 需未删除）
     */
    PageResponse<AppKubernetesClusterResponse> page(AppKubernetesClusterQueryRequest query);

    /**
     * 某应用部署在哪些集群（正向）
     */
    List<AppKubernetesClusterResponse> listByAppName(String appName);

    /**
     * 某集群上有哪些应用（反向）
     */
    List<AppKubernetesClusterResponse> listByClusterCode(String clusterCode);
}
