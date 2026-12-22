package app.itinerary.web;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;

/** 只有登入頁:帳號一律由管理者在資料庫新增(見 DEPLOY.md「新增帳號」),網站沒有註冊功能。 */
@Controller
public class AuthController {

    private final ObjectProvider<ClientRegistrationRepository> clientRegistrations;
    private final boolean googleLogin;

    public AuthController(ObjectProvider<ClientRegistrationRepository> clientRegistrations,
                          @Value("${itinerary.google-login.enabled:false}") boolean googleLogin) {
        this.clientRegistrations = clientRegistrations;
        this.googleLogin = googleLogin;
    }

    /** 和 SecurityConfig 的條件一致:開關打開而且有 Google 憑證,登入頁才出現 Google 按鈕。 */
    @ModelAttribute("googleEnabled")
    boolean googleEnabled() {
        return googleLogin && clientRegistrations.getIfAvailable() != null;
    }

    @GetMapping("/login")
    String login() {
        return "login";
    }
}
