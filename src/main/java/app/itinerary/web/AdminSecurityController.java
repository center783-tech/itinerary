package app.itinerary.web;

import app.itinerary.security.ItineraryPrincipal;
import app.itinerary.security.QrSvg;
import app.itinerary.security.Totp;
import app.itinerary.user.TotpService;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 管理員自己的安全設定:啟用雙重驗證、更換復原碼。尚未啟用的管理員只能進到這一頁(見 AdminTwoFactorGate)。 */
@Controller
public class AdminSecurityController {

    /** 設定到一半的密鑰只放在 session,確認第一組驗證碼正確之後才寫進資料庫。 */
    public static final String SETUP_SECRET = "ADMIN_2FA_SETUP_SECRET";
    private static final String ISSUER = "Itinerary";

    private final TotpService totp;

    public AdminSecurityController(TotpService totp) {
        this.totp = totp;
    }

    @GetMapping("/admin/security")
    String page(@AuthenticationPrincipal ItineraryPrincipal me, HttpSession session, Model model) {
        model.addAttribute("me", me);
        boolean enabled = totp.isEnabled(me.getUserId());
        model.addAttribute("enabled", enabled);
        if (enabled) {
            model.addAttribute("recoveryLeft", totp.recoveryCodesLeft(me.getUserId()));
        } else {
            String secret = (String) session.getAttribute(SETUP_SECRET);
            if (secret == null) {
                secret = Totp.newSecret();
                session.setAttribute(SETUP_SECRET, secret);
            }
            model.addAttribute("secret", String.join(" ", secret.split("(?<=\\G.{4})")));
            model.addAttribute("qr", QrSvg.dataUri(Totp.uri(ISSUER, me.getEmail(), secret)));
        }
        return "admin-security";
    }

    @PostMapping("/admin/security/enable")
    String enable(@AuthenticationPrincipal ItineraryPrincipal me, @RequestParam String code, HttpSession session,
                  RedirectAttributes redirect) {
        String secret = (String) session.getAttribute(SETUP_SECRET);
        if (secret == null) {
            redirect.addFlashAttribute("error", "設定逾時,請重新開始");
            return "redirect:/admin/security";
        }
        try {
            List<String> recovery = totp.enable(me.getUserId(), secret, code);
            session.removeAttribute(SETUP_SECRET);
            redirect.addFlashAttribute("recoveryCodes", recovery);
            redirect.addFlashAttribute("message", "雙重驗證已啟用");
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/security";
    }

    /** 復原碼快用完時換一組新的(舊的作廢)。雙重驗證是強制的,所以沒有關閉功能。 */
    @PostMapping("/admin/security/recovery-codes")
    String regenerate(@AuthenticationPrincipal ItineraryPrincipal me, @RequestParam String password,
                      @RequestParam String code, RedirectAttributes redirect) {
        try {
            redirect.addFlashAttribute("recoveryCodes", totp.regenerateRecoveryCodes(me.getUserId(), password, code));
            redirect.addFlashAttribute("message", "已換成新的復原碼,舊的都作廢了");
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/security";
    }
}
