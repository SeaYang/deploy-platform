package com.seayang.deploy.facade.response;

import lombok.Data;

import java.io.Serializable;

/**
 * 枚举下拉选项响应（供前端下拉框使用）
 */
@Data
public class EnumOptionResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 枚举编码（存 DB 的值）
     */
    private String code;

    /**
     * 枚举描述
     */
    private String description;

    public static EnumOptionResponse of(String code, String description) {
        EnumOptionResponse response = new EnumOptionResponse();
        response.setCode(code);
        response.setDescription(description);
        return response;
    }
}
