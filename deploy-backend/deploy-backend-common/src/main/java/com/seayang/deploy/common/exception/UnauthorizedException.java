package com.seayang.deploy.common.exception;

import com.seayang.deploy.common.result.Result;

/**
 * 未登录 / 权限不足异常。
 *
 * <p>用于登录态校验失败等场景，约定业务码为 401；前端据此跳转登录页。</p>
 */
public class UnauthorizedException extends BusinessException {

    private static final long serialVersionUID = 1L;

    /** 未登录业务码（对齐 HTTP 401 语义；HTTP 状态仍为 200，由 code 区分，与其余业务异常一致） */
    public static final int UNAUTHORIZED_CODE = 401;

    public UnauthorizedException(String message) {
        super(UNAUTHORIZED_CODE, message);
    }

    /** 便捷判断：某返回码是否为未登录 */
    public static boolean isUnauthorized(Result<?> result) {
        return result != null && result.getCode() == UNAUTHORIZED_CODE;
    }
}
