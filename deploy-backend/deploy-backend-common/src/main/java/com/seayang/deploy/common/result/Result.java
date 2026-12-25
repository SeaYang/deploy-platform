package com.seayang.deploy.common.result;

import lombok.Data;

/**
 * 统一返回结果封装
 *
 * @param <T> 数据类型
 */
@Data
public class Result<T> {

    /** 成功状态码（与 HTTP 200 对齐，和 pipeline-server 保持一致） */
    public static final int SUCCESS_CODE = 200;

    /** 失败状态码（与 HTTP 500 对齐；业务失败时 HTTP 状态仍为 200，由 code 区分） */
    public static final int FAIL_CODE = 500;

    private int code;

    private String message;

    private T data;

    private long timestamp = System.currentTimeMillis();

    public static <T> Result<T> success() {
        return success(null);
    }

    public static <T> Result<T> success(T data) {
        Result<T> result = new Result<>();
        result.setCode(SUCCESS_CODE);
        result.setMessage("success");
        result.setData(data);
        return result;
    }

    public static <T> Result<T> fail(String message) {
        return fail(FAIL_CODE, message);
    }

    public static <T> Result<T> fail(int code, String message) {
        Result<T> result = new Result<>();
        result.setCode(code);
        result.setMessage(message);
        return result;
    }

    public boolean isSuccess() {
        return this.code == SUCCESS_CODE;
    }
}
