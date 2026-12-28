package com.seayang.deploy.facade.response;

import com.seayang.deploy.common.constants.KubernetesClusterCredentialConstants;
import lombok.Data;

import java.io.Serializable;

/**
 * K8s 连接测试响应
 * <p>
 * "连不上"是测试的正常结果之一，用 success=false + stage + message 表达（HTTP 200 / code=200，决策 K9），
 * 只有入参非法才抛 BusinessException。
 */
@Data
public class KubernetesConnectionTestResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 两步是否都通过
     */
    private Boolean success;

    /**
     * 失败发生在哪一步：CONNECT（地址 / 证书）/ AUTH（token 无效）/ FORBIDDEN（token 有效但权限不足）/ OK
     */
    private String stage;

    /**
     * 成功时为"连接成功"；失败时为可读提示
     */
    private String message;

    /**
     * 第一步拿到的 gitVersion（第一步通过即有值，即便第二步失败）
     */
    private String serverVersion;

    /**
     * 两步总耗时（毫秒）
     */
    private Long costMs;

    public static KubernetesConnectionTestResponse ok(String serverVersion, long costMs) {
        KubernetesConnectionTestResponse response = new KubernetesConnectionTestResponse();
        response.setSuccess(true);
        response.setStage(KubernetesClusterCredentialConstants.STAGE_OK);
        response.setMessage(KubernetesClusterCredentialConstants.MSG_TEST_SUCCESS);
        response.setServerVersion(serverVersion);
        response.setCostMs(costMs);
        return response;
    }

    public static KubernetesConnectionTestResponse fail(String stage, String message,
                                                        String serverVersion, long costMs) {
        KubernetesConnectionTestResponse response = new KubernetesConnectionTestResponse();
        response.setSuccess(false);
        response.setStage(stage);
        response.setMessage(message);
        response.setServerVersion(serverVersion);
        response.setCostMs(costMs);
        return response;
    }
}
