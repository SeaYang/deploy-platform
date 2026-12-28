package com.seayang.deploy.common.exception;

import lombok.Getter;

/**
 * K8s 客户端调用异常（区别于 {@link BusinessException}）
 * <p>
 * 用于<b>执行器路径</b>：{@code KubernetesClient.getServerVersion} 等方法调用 K8s API 失败
 * （{@code ApiException} / {@code IOException}）时包装后原样抛给调用方，由后续执行器统一处理。
 * <p>
 * 连接探测路径<b>不走此异常</b>：{@code KubernetesConnectionTester} 自己把异常翻译成 stage + message
 * 填进 KubernetesConnectionTestResponse，"连不上"是测试的正常结果而非异常。
 * <p>
 * 安全约束：{@link #getMessage()} 只携带集群编码与 HTTP 状态，<b>不含 token 明文</b>；原始异常保留在
 * {@link #getCause()} 中便于日志排查，打印时同样禁止输出 token。
 */
@Getter
public class KubernetesClientException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * 失败阶段：CONNECT / AUTH / FORBIDDEN / UNKNOWN，见 KubernetesClusterCredentialConstants
     */
    private final String stage;

    /**
     * K8s API 返回的 HTTP 状态码；网络层异常（连接拒绝、超时等）为 -1
     */
    private final int httpStatus;

    public KubernetesClientException(String stage, String message, Throwable cause) {
        this(stage, resolveHttpStatus(cause), message, cause);
    }

    public KubernetesClientException(String stage, int httpStatus, String message, Throwable cause) {
        super(message, cause);
        this.stage = stage;
        this.httpStatus = httpStatus;
    }

    /**
     * 从 ApiException 中取 HTTP 状态码；其他异常视为网络层异常（-1）。
     * <p>
     * 通过反射读取 {@code getCode()} 而非直接依赖 client-java，避免 common 模块引入 K8s 客户端。
     */
    private static int resolveHttpStatus(Throwable cause) {
        if (cause == null) {
            return -1;
        }
        try {
            Object code = cause.getClass().getMethod("getCode").invoke(cause);
            return code instanceof Integer ? (Integer) code : -1;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }
}
