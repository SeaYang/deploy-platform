package com.seayang.deploy.common.lock;

import com.seayang.deploy.common.exception.BusinessException;

/**
 * 获取分布式锁失败。
 *
 * <p>继承 {@link BusinessException}，由现有
 * {@code GlobalExceptionHandler#handleBusinessException} 按 warn 日志 + 业务错误码处理，而不是落到兜底的
 * HTTP 500。</p>
 *
 * <p>两种触发场景，消息不同以便排障：</p>
 * <ul>
 *     <li>锁被他人持有且等待超时：属于正常业务拒绝；</li>
 *     <li>Redis 不可用（fail-fast）：受保护的操作被拒绝执行，不静默放行。</li>
 * </ul>
 */
public class LockAcquisitionException extends BusinessException {

    public LockAcquisitionException(String message) {
        super(message);
    }

    public LockAcquisitionException(String message, Throwable cause) {
        super(message);
        initCause(cause);
    }
}
