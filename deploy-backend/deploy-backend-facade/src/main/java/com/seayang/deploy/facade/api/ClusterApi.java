package com.seayang.deploy.facade.api;

import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.facade.request.ClusterCreateRequest;
import com.seayang.deploy.facade.request.ClusterQueryRequest;
import com.seayang.deploy.facade.response.ClusterResponse;
import com.seayang.deploy.facade.response.EnumOptionResponse;
import com.seayang.deploy.facade.response.PageResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 集群 API - 集群基础信息（对外的接口契约，由 service 模块实现）
 * <p>
 * 集群只提供新增、查询（决策 D7）：不提供修改与删除接口。
 */
public interface ClusterApi {

    /**
     * 新增集群
     */
    @PostMapping("/cluster")
    Result<ClusterResponse> create(@RequestBody ClusterCreateRequest request);

    /**
     * 根据主键查询集群
     */
    @GetMapping("/cluster/{id}")
    Result<ClusterResponse> get(@PathVariable("id") Long id);

    /**
     * 根据集群编码查询集群详情
     */
    @GetMapping("/cluster/detail")
    Result<ClusterResponse> getByCode(@RequestParam("code") String code);

    /**
     * 分页查询集群（支持 code 模糊、type / env 精确匹配）
     */
    @GetMapping("/cluster/page")
    Result<PageResponse<ClusterResponse>> page(ClusterQueryRequest query);

    /**
     * 集群下拉选项（全部未删除集群，按 code 升序；可按 type 过滤，如只取 K8s 集群）
     */
    @GetMapping("/cluster/options")
    Result<List<ClusterResponse>> options(@RequestParam(value = "type", required = false) String type);

    /**
     * 集群类型下拉选项
     */
    @GetMapping("/cluster/types")
    Result<List<EnumOptionResponse>> types();

    /**
     * 环境下拉选项
     */
    @GetMapping("/cluster/envs")
    Result<List<EnumOptionResponse>> envs();
}
