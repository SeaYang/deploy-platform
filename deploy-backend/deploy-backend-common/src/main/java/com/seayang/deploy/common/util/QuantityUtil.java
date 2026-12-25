package com.seayang.deploy.common.util;

import com.seayang.deploy.common.constants.AppKubernetesClusterConstants;
import com.seayang.deploy.common.exception.BusinessException;

import java.util.regex.Pattern;

/**
 * K8s Quantity 校验工具。
 * <p>
 * 平台只做基本格式校验（决策 R7），不转换为数值、不比较大小：
 * 完整语义（如 0.5 与 500m 等价、1Mi = 1024Ki）由 K8s API 在发布时负责解析。
 * <p>
 * K8s Quantity 语法（见 k8s.io/apimachinery/pkg/api/resource）：{@code [+-]?[0-9.]+(后缀)?}
 * <ul>
 *   <li>十进制后缀：{@code n u m k M G T P E}（k 为小写，其余大小写敏感）</li>
 *   <li>二进制后缀：{@code Ki Mi Gi Ti Pi Ei}</li>
 *   <li>指数记法：{@code e/E} 后跟带符号整数，如 {@code 1e3}、{@code 5e-2}</li>
 *   <li>字段缺省：无后缀时按字段类型解释（CPU 按核，内存按字节）</li>
 * </ul>
 */
public final class QuantityUtil {

    private QuantityUtil() {
    }

    /**
     * K8s Quantity 的基本格式（与 k8s.io/apimachinery quantity.go 的序列化定义一致）：
     * <pre>
     *   &lt;quantity&gt;     := &lt;signedNumber&gt;&lt;suffix&gt;
     *   &lt;signedNumber&gt; := [+-]? ( digits [. digits?] | . digits )
     *   &lt;suffix&gt;       := &lt;binarySI&gt; | &lt;decimalExponent&gt; | &lt;decimalSI&gt;
     *   &lt;binarySI&gt;      := Ki | Mi | Gi | Ti | Pi | Ei
     *   &lt;decimalSI&gt;      := n | u | m | k | M | G | T | P | E | (空)
     *   &lt;decimalExponent&gt; := [eE] [+-]? digits
     * </pre>
     * 后缀三选一：指数记法与 SI 后缀互斥（如 {@code 1e3Mi} 非法）。采用全匹配，避免 {@code 500mm}、{@code 2Gi3}、{@code m500} 通过。
     */
    private static final Pattern QUANTITY_PATTERN = Pattern.compile(
            "^[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+|[KMGTPE]i|[numkKMGTPE])?$");

    /**
     * 校验 Quantity 格式，不合法则抛 {@link BusinessException}。
     *
     * @param fieldName 字段名（用于错误提示，如 requestsCpu）
     * @param quantity  Quantity 原文（如 500m、2Gi、1.5、2）
     */
    public static void checkQuantity(String fieldName, String quantity) {
        if (quantity == null || !QUANTITY_PATTERN.matcher(quantity.trim()).matches()) {
            throw new BusinessException(String.format(
                    AppKubernetesClusterConstants.MSG_QUANTITY_INVALID, fieldName, quantity));
        }
    }

    /**
     * 判断 Quantity 格式是否合法。
     *
     * @param quantity Quantity 原文
     * @return 合法返回 true
     */
    public static boolean isValidQuantity(String quantity) {
        return quantity != null && QUANTITY_PATTERN.matcher(quantity.trim()).matches();
    }
}
