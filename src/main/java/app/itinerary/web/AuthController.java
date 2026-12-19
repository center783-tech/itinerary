package app.itinerary.web;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;

/** 只有登入頁:帳號一律由管理者在資料庫新增(見 DEPLOY.md「新增帳號」),網站沒有註冊功能。 */
@Controller
public class AuthController {

    private final ObjectProvider<ClientRegistrationRepository> clientRegistrations;

    public AuthController(ObjectProvider<ClientRegistrationRepository> clientRegistrations) {
        this.clientRegistrations = clientRegistrations;
    }

    @ModelAttribute("googleEnabled")
    boolean googleEnabled() {
        return clientRegistrations.getIfAvailable() != null;
    }

    @GetMapping("/login")
    String login() {
        return "login";
    }
}
