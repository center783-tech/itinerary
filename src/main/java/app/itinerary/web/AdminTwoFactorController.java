package app.itinerary.web;

import app.itinerary.security.AdminLoginSuccessHandler;
import app.itinerary.security.ItineraryPrincipal;
import app.itinerary.security.SecurityConfig;
import app.itinerary.user.AppUserRepository;
import app.itinerary.user.TotpService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 管理員登入的第二步:輸入驗證器 App 的 6 位數字,或一組復原碼。 */
@Controller
public class AdminTwoFactorController {

    private static final Duration PENDING_TTL = Duration.ofMinutes(5);
    private static final int MAX_TRIES = 5;

    private final TotpService totp;
    private final AppUserRepository users;
    private final Clock clock;

    public AdminTwoFactorController(TotpService totp, AppUserRepository users, Clock clock) {
        this.totp = totp;
        this.users = users;
        this.clock = clock;
    }

    @GetMapping("/admin/login/2fa")
    String form(HttpServletRequest request) {
        return pendingUser(request.getSession(false)) == null ? "redirect:/admin/login" : "admin-2fa";
    }

    @PostMapping("/admin/login/2fa")
    String verify(@RequestParam String code, HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        Long userId = pendingUser(session);
        if (userId == null) {
            return "redirect:/admin/login";
        }
        TotpService.Result result = totp.verify(userId, code);
        if (result == TotpService.Result.OK) {
            signIn(userId, request, response);
            clearPending(session);
            // 登入後換新的 session 代號,防止 session 固定攻擊;一般使用者那一邊的登入欄位會跟著保留。
            request.changeSessionId();
            return "redirect:/admin/users";
        }
        if (result == TotpService.Result.LOCKED) {
            clearPending(session);
            return "redirect:/admin/login?locked";
        }
        int tries = (Integer) session.getAttribute(AdminLoginSuccessHandler.PENDING_TRIES) + 1;
        if (tries >= MAX_TRIES) {
            clearPending(session);
            return "redirect:/admin/login?twofactor";
        }
        session.setAttribute(AdminLoginSuccessHandler.PENDING_TRIES, tries);
        return "redirect:/admin/login/2fa?error";
    }

    private void signIn(Long userId, HttpServletRequest request, HttpServletResponse response) {
        ItineraryPrincipal principal = ItineraryPrincipal.forPassword(users.findById(userId).orElseThrow());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        SecurityConfig.adminContextRepository().saveContext(context, request, response);
    }

    /** 密碼已通過、還在等第二步的帳號;逾時或欄位不齊就當作沒有。 */
    private Long pendingUser(HttpSession session) {
        if (session == null) {
            return null;
        }
        Object user = session.getAttribute(AdminLoginSuccessHandler.PENDING_USER);
        Object at = session.getAttribute(AdminLoginSuccessHandler.PENDING_AT);
        if (!(user instanceof Long id) || !(at instanceof Instant started)
                || !(session.getAttribute(AdminLoginSuccessHandler.PENDING_TRIES) instanceof Integer)) {
            return null;
        }
        if (started.plus(PENDING_TTL).isBefore(clock.instant())) {
            clearPending(session);
            return null;
        }
        return id;
    }

    private static void clearPending(HttpSession session) {
        session.removeAttribute(AdminLoginSuccessHandler.PENDING_USER);
        session.removeAttribute(AdminLoginSuccessHandler.PENDING_AT);
        session.removeAttribute(AdminLoginSuccessHandler.PENDING_TRIES);
    }
}
