package com.seayang.deploy.service.k8s;

import com.seayang.deploy.common.constants.KubernetesClusterCredentialConstants;
import io.kubernetes.client.openapi.ApiException;

import javax.net.ssl.SSLException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * K8s 调用异常 → 探测阶段（stage）的可读翻译（探测路径与执行器路径共用）
 * <p>
 * 阶段定义（设计文档 4.4）：
 * <ul>
 *   <li>CONNECT：地址不可达 / 证书校验失败 / 第一步 /version 非 2xx</li>
 *   <li>AUTH：第二步 listPods 返回 401，token 无效或过期</li>
 *   <li>FORBIDDEN：第二步 listPods 返回 403，token 有效但 RBAC 不足</li>
 *   <li>UNKNOWN：其他 HTTP 状态或响应解析失败</li>
 * </ul>
 * 日志与提示只携带 URL 与 HTTP 状态，<b>严禁携带 token</b>。
 */
final class KubernetesErrorTranslator {

    private static final Pattern REASON_PATTERN = Pattern.compile("\"reason\"\\s*:\\s*\"([^\"]+)\"");

    /** 沿 cause 链向上查找的最大深度，防止异常链成环 */
    private static final int MAX_CAUSE_DEPTH = 10;

    private KubernetesErrorTranslator() {
    }

    /** 判定是否为证书 / TLS 握手类异常（含 OkHttp 包装的 SSLPeerUnverifiedException 等） */
    static boolean isSslFailure(Throwable t) {
        return hasCause(t, c -> c instanceof SSLException
                || c.getClass().getName().contains("SSL")
                || c.getClass().getName().contains("Certificate"));
    }

    /** 判定是否为连接层失败：拒绝 / 超时 / DNS 失败 */
    static boolean isConnectFailure(Throwable t) {
        return hasCause(t, c -> c instanceof ConnectException
                || c instanceof SocketTimeoutException
                || c instanceof UnknownHostException);
    }

    /** 第一步（GET /version）失败归类：网络 / 证书 → CONNECT；401 / 403 → CONNECT（匿名访问被禁）；其他 → UNKNOWN */
    static String versionStage(Throwable t) {
        if (t instanceof ApiException) {
            int code = ((ApiException) t).getCode();
            return code == 401 || code == 403 || isNetworkCode(code)
                    ? KubernetesClusterCredentialConstants.STAGE_CONNECT
                    : KubernetesClusterCredentialConstants.STAGE_UNKNOWN;
        }
        return KubernetesClusterCredentialConstants.STAGE_CONNECT;
    }

    /** 第一步失败提示 */
    static String versionMessage(Throwable t) {
        if (t instanceof ApiException) {
            ApiException e = (ApiException) t;
            if (isNetworkCode(e.getCode())) {
                // client-java 把 IOException 包装成 ApiException 且 code=0，需按网络 / 证书异常翻译
                return isSslFailure(e)
                        ? KubernetesClusterCredentialConstants.MSG_SSL_FAILED
                        : KubernetesClusterCredentialConstants.MSG_CONNECT_FAILED;
            }
            if (e.getCode() == 401) {
                return KubernetesClusterCredentialConstants.MSG_VERSION_UNAUTHORIZED;
            }
            if (e.getCode() == 403) {
                return KubernetesClusterCredentialConstants.MSG_VERSION_FORBIDDEN;
            }
            return String.format(KubernetesClusterCredentialConstants.MSG_SERVER_ERROR, e.getCode());
        }
        if (isSslFailure(t)) {
            return KubernetesClusterCredentialConstants.MSG_SSL_FAILED;
        }
        return KubernetesClusterCredentialConstants.MSG_CONNECT_FAILED;
    }

    /** 第二步（listPods）失败归类：401 → AUTH；403 → FORBIDDEN；网络 / 证书 → CONNECT；其他 → UNKNOWN */
    static String authStage(Throwable t) {
        if (t instanceof ApiException) {
            int code = ((ApiException) t).getCode();
            if (code == 401) {
                return KubernetesClusterCredentialConstants.STAGE_AUTH;
            }
            if (code == 403) {
                return KubernetesClusterCredentialConstants.STAGE_FORBIDDEN;
            }
            return isNetworkCode(code)
                    ? KubernetesClusterCredentialConstants.STAGE_CONNECT
                    : KubernetesClusterCredentialConstants.STAGE_UNKNOWN;
        }
        return KubernetesClusterCredentialConstants.STAGE_CONNECT;
    }

    /** 第二步失败提示；403 时附带 API Server 返回的 reason，便于定位是哪个 SA 缺权限 */
    static String authMessage(Throwable t) {
        if (t instanceof ApiException) {
            ApiException e = (ApiException) t;
            if (isNetworkCode(e.getCode())) {
                return isSslFailure(e)
                        ? KubernetesClusterCredentialConstants.MSG_SSL_FAILED
                        : KubernetesClusterCredentialConstants.MSG_CONNECT_FAILED;
            }
            if (e.getCode() == 401) {
                return KubernetesClusterCredentialConstants.MSG_AUTH_FAILED;
            }
            if (e.getCode() == 403) {
                String reason = extractReason(e);
                return reason == null
                        ? KubernetesClusterCredentialConstants.MSG_FORBIDDEN
                        : KubernetesClusterCredentialConstants.MSG_FORBIDDEN + "（reason=" + reason + "）";
            }
            return String.format(KubernetesClusterCredentialConstants.MSG_SERVER_ERROR, e.getCode());
        }
        if (isSslFailure(t)) {
            return KubernetesClusterCredentialConstants.MSG_SSL_FAILED;
        }
        return KubernetesClusterCredentialConstants.MSG_CONNECT_FAILED;
    }

    /**
     * client-java 把底层 IOException（连接拒绝 / 超时 / DNS 失败 / TLS）包装成 ApiException 且 code = 0，
     * 并非真实的 HTTP 状态，需按网络异常处理。
     */
    static boolean isNetworkCode(int code) {
        return code <= 0;
    }

    /** 提取 ApiException 响应体中的 reason（如 Forbidden），非 ApiException 返回 null */
    static String extractReason(Throwable t) {
        if (!(t instanceof ApiException)) {
            return null;
        }
        String body = ((ApiException) t).getResponseBody();
        if (body == null || body.isEmpty()) {
            return null;
        }
        Matcher m = REASON_PATTERN.matcher(body);
        return m.find() ? m.group(1) : null;
    }

    private static boolean hasCause(Throwable t, Predicate<Throwable> predicate) {
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth++ < MAX_CAUSE_DEPTH) {
            if (predicate.test(cur)) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}
