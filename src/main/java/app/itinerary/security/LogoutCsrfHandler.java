package app.itinerary.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.csrf.CsrfException;

/**
 * 按「登出」時 CSRF token 不對,多半是頁面開太久、登入已過期(token 跟著 session 一起不見了),
 * 或在別的分頁重新登入過。原本會看到 403 錯誤頁,改成:
 * <ul>
 *   <li>已經沒有登入 → 直接到登入頁(本來就等於登出了)。</li>
 *   <li>還在登入中 → 不登出(token 不對就不照做,CSRF 防護不變),回到首頁拿一張有新 token 的頁面,再按一次就能登出。</li>
 * </ul>
 * 只掛在登出網址上;其他請求的 token 不對照舊回 403。
 */
final class LogoutCsrfHandler implements AccessDeniedHandler {

    private final String loggedOutUrl;
    private final String signedInUrl;
    private final AccessDeniedHandler fallback = new AccessDeniedHandlerImpl();
    private final AuthenticationTrustResolverImpl trust = new AuthenticationTrustResolverImpl();

    LogoutCsrfHandler(String loggedOutUrl, String signedInUrl) {
        this.loggedOutUrl = loggedOutUrl;
        this.signedInUrl = signedInUrl;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException denied)
            throws IOException, ServletException {
        if (!(denied instanceof CsrfException)) {
            fallback.handle(request, response, denied);
            return;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean signedIn = auth != null && trust.isAuthenticated(auth);
        response.sendRedirect(request.getContextPath() + (signedIn ? signedInUrl : loggedOutUrl));
    }
}
