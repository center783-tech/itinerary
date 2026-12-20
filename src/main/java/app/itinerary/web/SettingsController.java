package app.itinerary.web;

import app.itinerary.push.PushService;
import app.itinerary.security.ItineraryPrincipal;
import app.itinerary.user.UserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** 手機與提醒:推播提醒設定與行事曆訂閱連結(ICS)。 */
@Controller
public class SettingsController {

    private final UserService users;
    private final PushService push;

    public SettingsController(UserService users, PushService push) {
        this.users = users;
        this.push = push;
    }

    @GetMapping("/settings")
    String settings(@AuthenticationPrincipal ItineraryPrincipal principal, Model model) {
        String baseUrl = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        String icsUrl = baseUrl + "/ics/" + users.icsToken(principal.getUserId()) + ".ics";
        model.addAttribute("me", principal);
        model.addAttribute("icsUrl", icsUrl);
        // webcal:// 會讓手機與電腦直接開啟「訂閱行事曆」,不必先下載檔案。
        model.addAttribute("webcalUrl", icsUrl.replaceFirst("^https?://", "webcal://"));
        model.addAttribute("reminderMinutes", users.reminderMinutes(principal.getUserId()));
        model.addAttribute("reminderChoices", UserService.REMINDER_CHOICES);
        model.addAttribute("subscriptions", push.count(principal.getUserId()));
        return "settings";
    }

    @PostMapping("/settings/reminder")
    String reminder(@AuthenticationPrincipal ItineraryPrincipal principal, @RequestParam int minutes) {
        try {
            users.updateReminderMinutes(principal.getUserId(), minutes);
        } catch (IllegalArgumentException e) {
            return "redirect:/settings?reminderError";
        }
        return "redirect:/settings?reminderSaved";
    }

    @PostMapping("/settings/theme")
    String theme(@AuthenticationPrincipal ItineraryPrincipal principal, @RequestParam(required = false) String accent,
                 @RequestParam String mode) {
        try {
            users.updateTheme(principal.getUserId(), accent, mode);
        } catch (IllegalArgumentException e) {
            return "redirect:/settings?themeError";
        }
        return "redirect:/settings?themeSaved";
    }

    @PostMapping("/settings/password")
    String password(@AuthenticationPrincipal ItineraryPrincipal principal, @RequestParam String oldPassword,
                    @RequestParam String newPassword, @RequestParam(required = false) String passwordConfirm,
                    RedirectAttributes redirect) {
        // 瀏覽器端也會檢查兩次是否一致,這裡擋掉繞過畫面的請求
        if (!newPassword.equals(passwordConfirm)) {
            redirect.addFlashAttribute("passwordError", "兩次輸入的新密碼不一致");
            return "redirect:/settings";
        }
        try {
            users.changePassword(principal.getUserId(), oldPassword, newPassword);
            redirect.addFlashAttribute("passwordSaved", "密碼已更新");
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("passwordError", e.getMessage());
        }
        return "redirect:/settings";
    }

    @PostMapping("/settings/ics/regenerate")
    String regenerate(@AuthenticationPrincipal ItineraryPrincipal principal) {
        users.regenerateIcsToken(principal.getUserId());
        return "redirect:/settings?regenerated";
    }
}
