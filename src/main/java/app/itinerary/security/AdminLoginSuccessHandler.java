package app.itinerary.security;

import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;

/**
 * 管理員密碼通過之後:沒啟用雙重驗證就直接進後台;啟用了就先把剛建立的登入狀態拿掉,
 * 只在 session 記下「密碼已通過、等第二步」,由 /admin/login/2fa 驗證通過才真正登入。
 */
public class AdminLoginSuccessHandler implements AuthenticationSuccessHandler {

    public static final String PENDING_USER = "ADMIN_2FA_USER";
    public static final String PENDING_AT = "ADMIN_2FA_AT";
    public static final String PENDING_TRIES = "ADMIN_2FA_TRIES";

    private final AppUserRepository users;
    private final Clock clock;
    private final boolean requireTwoFactor;

    public AdminLoginSuccessHandler(AppUserRepository users, Clock clock, boolean requireTwoFactor) {
        this.users = users;
        this.clock = clock;
        this.requireTwoFactor = requireTwoFactor;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        ItineraryPrincipal me = (ItineraryPrincipal) authentication.getPrincipal();
        boolean secondFactor = users.findById(me.getUserId()).map(AppUser::isTotpEnabled).orElse(false);
        if (!secondFactor) {
            // 強制模式:還沒設定雙重驗證的管理員只能先去設定,見 AdminTwoFactorGate。
            response.sendRedirect(request.getContextPath() + (requireTwoFactor ? "/admin/security" : "/admin/users"));
            return;
        }
        HttpSession session = request.getSession();
        session.removeAttribute(SecurityConfig.ADMIN_CONTEXT_KEY);
        SecurityContextHolder.clearContext();
        session.setAttribute(PENDING_USER, me.getUserId());
        session.setAttribute(PENDING_AT, clock.instant());
        session.setAttribute(PENDING_TRIES, 0);
        response.sendRedirect(request.getContextPath() + "/admin/login/2fa");
    }
}
