package com.seayang.deploy.service.service;

import com.seayang.deploy.facade.request.AppCreateRequest;
import com.seayang.deploy.facade.request.AppQueryRequest;
import com.seayang.deploy.facade.response.AppResponse;
import com.seayang.deploy.facade.response.PageResponse;

import java.util.List;

/**
 * 应用基础信息服务（只新增、查询，决策 D7）
 */
public interface AppService {

    /**
     * 新增应用（app_name 在未删除记录中唯一）
     */
    AppResponse create(AppCreateRequest request);

    /**
     * 根据主键查询
     */
    AppResponse getById(Long id);

    /**
     * 根据应用名查询
     */
    AppResponse getByAppName(String appName);

    /**
     * 分页查询（appName 模糊、programmingLanguage 精确）
     */
    PageResponse<AppResponse> page(AppQueryRequest query);

    /**
     * 下拉选项：全部未删除应用，按 app_name 升序
     */
    List<AppResponse> listOptions();
}
