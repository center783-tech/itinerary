package app.itinerary.security;

import app.itinerary.user.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 已登入的人每個請求都確認帳號還在、沒有被管理員停用;停用的話立刻登出並回到登入頁。
 * 只有一群朋友在用,每個請求多查一次帳號沒有負擔。
 */
@Component
public class AccountStatusInterceptor implements HandlerInterceptor {

    private final UserService users;

    public AccountStatusInterceptor(UserService users) {
        this.users = users;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof ItineraryPrincipal me
                && !users.isActive(me.getUserId())) {
            SecurityContextHolder.clearContext();
            // 只拿掉這一邊的登入,同一瀏覽器上另一邊(管理員/一般使用者)的登入不受影響。
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.removeAttribute(me.isAdmin() ? SecurityConfig.ADMIN_CONTEXT_KEY : SecurityConfig.USER_CONTEXT_KEY);
            }
            String login = me.isAdmin() ? "/admin/login?disabled" : "/login?disabled";
            response.sendRedirect(request.getContextPath() + login);
            return false;
        }
        return true;
    }
}
