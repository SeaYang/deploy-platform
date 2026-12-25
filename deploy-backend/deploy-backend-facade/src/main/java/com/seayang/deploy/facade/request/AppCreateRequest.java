package com.seayang.deploy.facade.request;

import lombok.Data;

import java.io.Serializable;

/**
 * 应用新增入参
 * <p>
 * 应用只提供新增、查询（决策 D7），不提供修改与删除接口，因此没有 UpdateRequest。
 */
@Data
public class AppCreateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 应用名（必填，业务键，创建后不可变，长度 ≤ 200）
     */
    private String appName;

    /**
     * 编程语言（可选，首字母大写，填语言本身，如 Java / Go / JavaScript，长度 ≤ 50）
     */
    private String programmingLanguage;
}
