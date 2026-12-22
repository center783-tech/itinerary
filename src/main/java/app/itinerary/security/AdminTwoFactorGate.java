package app.itinerary.security;

import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 強制管理員啟用雙重驗證:還沒啟用的管理員,除了安全設定頁(與登出)之外的後台頁面一律導去設定。
 * 每個請求都查資料庫,所以另一位管理員剛重設了某人的雙重驗證,對方下一個請求就會被擋下。
 */
public class AdminTwoFactorGate implements HandlerInterceptor {

    private final AppUserRepository users;

    public AdminTwoFactorGate(AppUserRepository users) {
        this.users = users;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof ItineraryPrincipal me && me.isAdmin()
                && !users.findById(me.getUserId()).map(AppUser::isTotpEnabled).orElse(false)) {
            response.sendRedirect(request.getContextPath() + "/admin/security");
            return false;
        }
        return true;
    }
}
