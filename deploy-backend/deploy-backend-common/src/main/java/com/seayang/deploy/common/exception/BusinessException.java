package com.seayang.deploy.common.exception;

import com.seayang.deploy.common.result.Result;
import lombok.Getter;

/**
 * 业务异常
 */
@Getter
public class BusinessException extends RuntimeException {

    private final int code;

    public BusinessException(String message) {
        this(Result.FAIL_CODE, message);
    }

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }
}
