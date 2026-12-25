package com.seayang.deploy.facade.request;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 应用列表查询条件（分页 GET + query 对象绑定）
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AppQueryRequest extends PageQuery {

    /**
     * 应用名（模糊匹配，可为空）
     */
    private String appName;

    /**
     * 编程语言（精确匹配，可为空）
     */
    private String programmingLanguage;
}
