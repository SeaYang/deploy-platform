package com.seayang.deploy.facade.api;

import com.seayang.deploy.common.result.Result;
import com.seayang.deploy.facade.request.AppCreateRequest;
import com.seayang.deploy.facade.request.AppQueryRequest;
import com.seayang.deploy.facade.response.AppResponse;
import com.seayang.deploy.facade.response.EnumOptionResponse;
import com.seayang.deploy.facade.response.PageResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 应用 API - 应用基础信息（对外的接口契约，由 service 模块实现）
 * <p>
 * 应用只提供新增、查询（决策 D7）：不提供修改与删除接口，与上游同步场景下的真实使用方式一致。
 */
public interface AppApi {

    /**
     * 新增应用
     */
    @PostMapping("/app")
    Result<AppResponse> create(@RequestBody AppCreateRequest request);

    /**
     * 根据主键查询应用
     */
    @GetMapping("/app/{id}")
    Result<AppResponse> get(@PathVariable("id") Long id);

    /**
     * 根据应用名查询应用详情
     */
    @GetMapping("/app/detail")
    Result<AppResponse> getByAppName(@RequestParam("appName") String appName);

    /**
     * 分页查询应用（支持 appName 模糊、programmingLanguage 精确匹配）
     */
    @GetMapping("/app/page")
    Result<PageResponse<AppResponse>> page(AppQueryRequest query);

    /**
     * 应用下拉选项（全部未删除应用，按 app_name 升序）
     */
    @GetMapping("/app/options")
    Result<List<AppResponse>> options();

    /**
     * 编程语言下拉选项（枚举）
     */
    @GetMapping("/app/languages")
    Result<List<EnumOptionResponse>> languages();
}
