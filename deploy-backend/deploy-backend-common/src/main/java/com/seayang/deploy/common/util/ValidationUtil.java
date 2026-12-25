package com.seayang.deploy.common.util;

import com.seayang.deploy.common.constants.CommonConstants;
import com.seayang.deploy.common.exception.BusinessException;

/**
 * 入参通用校验工具：去空格、必填、长度校验。
 * <p>
 * 业务键（app_name / code / cluster_code）入参统一 trim 后校验与落库，避免 " order-service " 与 "order-service" 被视为两个键。
 */
public final class ValidationUtil {

    private ValidationUtil() {
    }

    /**
     * 必填字符串校验：去首尾空格后非空，否则抛 {@link BusinessException}。
     *
     * @param value      原始值
     * @param message    错误提示
     * @return 去空格后的值
     */
    public static String requireText(String value, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new BusinessException(message);
        }
        return value.trim();
    }

    /**
     * 可选字符串规范化：去首尾空格，空串转为 null（可空字段不存空串，与 VARCHAR NULL 语义一致）。
     *
     * @param value 原始值
     * @return 规范化后的值，或 null
     */
    public static String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 最大长度校验，超长抛 {@link BusinessException}。
     *
     * @param value       已 trim 的值
     * @param maxLength   最大长度
     * @param messageTpl  错误提示模板（含 %d 占位）
     */
    public static void checkMaxLength(String value, int maxLength, String messageTpl) {
        if (value != null && value.length() > maxLength) {
            throw new BusinessException(String.format(messageTpl, maxLength));
        }
    }

    /**
     * 校验业务键（app_name / code / cluster_code）：必填 + 长度 ≤ 200。
     *
     * @param value         原始值
     * @param requiredMessage 必填错误提示
     * @param tooLongMessageTemplate 超长错误提示模板
     * @return 去空格后的业务键
     */
    public static String checkBusinessKey(String value, String requiredMessage, String tooLongMessageTemplate) {
        String key = requireText(value, requiredMessage);
        checkMaxLength(key, CommonConstants.MAX_BUSINESS_KEY_LENGTH, tooLongMessageTemplate);
        return key;
    }
}
