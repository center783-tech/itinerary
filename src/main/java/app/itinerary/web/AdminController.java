package app.itinerary.web;

import app.itinerary.security.ItineraryPrincipal;
import app.itinerary.user.AccountAdminService;
import app.itinerary.user.AppUser;
import app.itinerary.user.TotpService;
import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 管理員後台:帳號管理。不是管理員的人一律 404(由 {@link AccountAdminService} 檢查)。 */
@Controller
public class AdminController {

    private final AccountAdminService admin;
    private final UserService users;
    private final TotpService totp;
    private final ObjectProvider<ClientRegistrationRepository> clientRegistrations;
    private final boolean googleLogin;

    public AdminController(AccountAdminService admin, UserService users, TotpService totp,
                           ObjectProvider<ClientRegistrationRepository> clientRegistrations,
                           @Value("${itinerary.google-login.enabled:false}") boolean googleLogin) {
        this.admin = admin;
        this.users = users;
        this.totp = totp;
        this.clientRegistrations = clientRegistrations;
        this.googleLogin = googleLogin;
    }

    /** 管理員專用登入頁:只有 Email + 密碼,沒有 Google 登入。 */
    @GetMapping("/admin/login")
    String login() {
        return "admin-login";
    }

    @GetMapping("/admin")
    String home() {
        return "redirect:/admin/users";
    }

    /** 帳號清單:每頁 {@value AccountAdminService#PAGE_SIZE} 筆,可用名稱或 Email 搜尋(在資料庫做)。 */
    @GetMapping("/admin/users")
    String users(@AuthenticationPrincipal ItineraryPrincipal me, @RequestParam(required = false) String q,
                 @RequestParam(defaultValue = "1") int page, Model model) {
        String query = AccountAdminService.cleanQuery(q);
        Page<AppUser> accounts = admin.page(me.getUserId(), query, page);
        model.addAttribute("me", me);
        model.addAttribute("accounts", accounts);
        model.addAttribute("users", accounts.getContent());
        // 沒搜尋時是 null,分頁連結就不會多出空的 q=
        model.addAttribute("q", query.isEmpty() ? null : query);
        model.addAttribute("currentPage", accounts.getNumber() + 1);
        model.addAttribute("pageLinks", pageLinks(accounts.getNumber() + 1, accounts.getTotalPages()));
        model.addAttribute("roles", UserRole.values());
        model.addAttribute("minPassword", AccountAdminService.MIN_PASSWORD);
        model.addAttribute("totpEnabled", totp.isEnabled(me.getUserId()));
        model.addAttribute("googleEnabled", googleLogin && clientRegistrations.getIfAvailable() != null);
        return "admin-users";
    }

    /**
     * 分頁列上要顯示的頁碼。頁數不多(7 頁以內)就全部列出;太多時只列第一頁、最後一頁與目前頁的前後一頁,
     * 中間跳過的地方放 null(畫面顯示成「…」)。
     */
    static List<Integer> pageLinks(int current, int total) {
        List<Integer> links = new ArrayList<>();
        if (total <= 7) {
            for (int i = 1; i <= total; i++) {
                links.add(i);
            }
            return links;
        }
        int previous = 0;
        for (int i = 1; i <= total; i++) {
            if (i == 1 || i == total || Math.abs(i - current) <= 1) {
                if (previous != 0 && i - previous > 1) {
                    links.add(null);
                }
                links.add(i);
                previous = i;
            }
        }
        return links;
    }

    @PostMapping("/admin/users")
    String create(@AuthenticationPrincipal ItineraryPrincipal me, @RequestParam String email,
                  @RequestParam String displayName, @RequestParam(required = false) String password,
                  @RequestParam UserRole role, @RequestParam(required = false) String q,
                  @RequestParam(defaultValue = "1") int page, RedirectAttributes redirect) {
        try {
            AppUser user = admin.create(me.getUserId(), email, displayName, password, role);
            redirect.addFlashAttribute("message", "已新增帳號 " + user.getEmail() + "(" + role.getLabel() + ")");
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            redirect.addFlashAttribute("draftEmail", email);
            redirect.addFlashAttribute("draftName", displayName);
            redirect.addFlashAttribute("draftRole", role);
        }
        return backToList(redirect, q, page);
    }

    /** 管理員自己的介面設定頁(管理員沒有 /settings 頁);跟帳號管理分開。表單用 ThemeAdvice 放進 model 的 theme。 */
    @GetMapping("/admin/theme")
    String themePage(@AuthenticationPrincipal ItineraryPrincipal me, Model model) {
        model.addAttribute("me", me);
        return "admin-theme";
    }

    /** 儲存後停留在介面設定頁。 */
    @PostMapping("/admin/theme")
    String theme(@AuthenticationPrincipal ItineraryPrincipal me, @RequestParam(required = false) String accent,
                 @RequestParam String mode, RedirectAttributes redirect) {
        try {
            users.updateTheme(me.getUserId(), accent, mode);
            redirect.addFlashAttribute("message", "已儲存介面顏色");
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/theme";
    }

    // 以下的帳號操作都會帶上清單目前的搜尋字串(q)與頁碼(page),做完回到原本那一頁。

    @PostMapping("/admin/users/{id}/role")
    String role(@AuthenticationPrincipal ItineraryPrincipal me, @PathVariable Long id, @RequestParam UserRole role,
                @RequestParam(required = false) String q, @RequestParam(defaultValue = "1") int page,
                RedirectAttributes redirect) {
        return run(redirect, q, page, "已變更層級", () -> admin.changeRole(me.getUserId(), id, role));
    }

    @PostMapping("/admin/users/{id}/email")
    String email(@AuthenticationPrincipal ItineraryPrincipal me, @PathVariable Long id, @RequestParam String email,
                 @RequestParam(required = false) String q, @RequestParam(defaultValue = "1") int page,
                 RedirectAttributes redirect) {
        return run(redirect, q, page, "已修改 Email", () -> admin.changeEmail(me.getUserId(), id, email));
    }

    @PostMapping("/admin/users/{id}/password")
    String password(@AuthenticationPrincipal ItineraryPrincipal me, @PathVariable Long id,
                    @RequestParam String password, @RequestParam(required = false) String passwordConfirm,
                    @RequestParam(required = false) String q, @RequestParam(defaultValue = "1") int page,
                    RedirectAttributes redirect) {
        // 瀏覽器端也會檢查,這裡擋掉繞過畫面直接送出的請求
        if (!password.equals(passwordConfirm)) {
            redirect.addFlashAttribute("error", "兩次輸入的密碼不一致");
            return backToList(redirect, q, page);
        }
        return run(redirect, q, page, "已重設密碼", () -> admin.resetPassword(me.getUserId(), id, password));
    }

    @PostMapping("/admin/users/{id}/enabled")
    String enabled(@AuthenticationPrincipal ItineraryPrincipal me, @PathVariable Long id,
                   @RequestParam boolean enabled, @RequestParam(required = false) String q,
                   @RequestParam(defaultValue = "1") int page, RedirectAttributes redirect) {
        return run(redirect, q, page, enabled ? "已啟用帳號" : "已停用帳號",
                () -> admin.setEnabled(me.getUserId(), id, enabled));
    }

    /** 另一位管理員替手機遺失、復原碼也用完的管理員重設雙重驗證(不能重設自己)。 */
    @PostMapping("/admin/users/{id}/totp-reset")
    String resetTotp(@AuthenticationPrincipal ItineraryPrincipal me, @PathVariable Long id,
                     @RequestParam(required = false) String q, @RequestParam(defaultValue = "1") int page,
                     RedirectAttributes redirect) {
        return run(redirect, q, page, "已重設雙重驗證", () -> totp.reset(me.getUserId(), id));
    }

    private static String run(RedirectAttributes redirect, String q, int page, String done, Runnable action) {
        try {
            action.run();
            redirect.addFlashAttribute("message", done);
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return backToList(redirect, q, page);
    }

    /** 回到帳號清單原本的搜尋與頁碼(RedirectAttributes 會幫忙做網址編碼;第 1 頁、沒搜尋時網址不帶參數)。 */
    private static String backToList(RedirectAttributes redirect, String q, int page) {
        String query = AccountAdminService.cleanQuery(q);
        if (!query.isEmpty()) {
            redirect.addAttribute("q", query);
        }
        if (page > 1) {
            redirect.addAttribute("page", page);
        }
        return "redirect:/admin/users";
    }
}
