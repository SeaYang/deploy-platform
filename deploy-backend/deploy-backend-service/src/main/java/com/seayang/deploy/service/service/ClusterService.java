package com.seayang.deploy.service.service;

import com.seayang.deploy.facade.request.ClusterCreateRequest;
import com.seayang.deploy.facade.request.ClusterQueryRequest;
import com.seayang.deploy.facade.response.ClusterResponse;
import com.seayang.deploy.facade.response.PageResponse;

import java.util.List;

/**
 * 集群基础信息服务（只新增、查询，决策 D7）
 */
public interface ClusterService {

    /**
     * 新增集群（code 在未删除记录中唯一）
     */
    ClusterResponse create(ClusterCreateRequest request);

    /**
     * 根据主键查询
     */
    ClusterResponse getById(Long id);

    /**
     * 根据集群编码查询
     */
    ClusterResponse getByCode(String code);

    /**
     * 分页查询（code 模糊、type / env 精确）
     */
    PageResponse<ClusterResponse> page(ClusterQueryRequest query);

    /**
     * 下拉选项：未删除集群，按 code 升序；type 为空时返回全部
     */
    List<ClusterResponse> listOptions(String type);
}
