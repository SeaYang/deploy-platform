package com.seayang.deploy.common.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 用户 ID 过滤器。
 *
 * <p>从请求头 {@code x-user-id} 中提取登录用户 ID 并写入 {@link UserContext}，
 * 供后续业务代码（含 {@link LoginAspect}）使用。</p>
 *
 * <p>关键点：无论业务是否抛异常，都必须在 {@code finally} 中清除 ThreadLocal，
 * 避免在 Tomcat 线程复用场景下出现用户串号与内存泄漏。</p>
 *
 * <p>注意：本过滤器只负责“提取并透传”，不做拒绝；是否必须登录由 {@link RequireLogin} 决定，
 * 这样健康检查等无需登录的接口（{@code /admin/health}、{@code /actuator/health}）不受影响。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class UserIdFilter extends OncePerRequestFilter {

    /**
     * 登录用户 ID 的请求头名称。
     */
    public static final String HEADER_USER_ID = "x-user-id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            // 优先从请求头获取；header 没有时回退到 query param（用于 EventSource 等无法自定义 header 的场景）
            String userId = request.getHeader(HEADER_USER_ID);
            if (isBlank(userId)) {
                userId = request.getParameter(HEADER_USER_ID);
            }
            if (!isBlank(userId)) {
                UserContext.setUserId(userId.trim());
            }
            filterChain.doFilter(request, response);
        } finally {
            // 确保线程复用前清理，避免串号与内存泄漏
            UserContext.clear();
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
