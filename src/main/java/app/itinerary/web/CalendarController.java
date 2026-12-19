package app.itinerary.web;

import app.itinerary.calendar.Calendar;
import app.itinerary.calendar.CalendarRole;
import app.itinerary.calendar.CalendarService;
import app.itinerary.security.ItineraryPrincipal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 行事曆的管理:建立共用行事曆、成員與權限、邀請、疊加顯示。 */
@Controller
public class CalendarController {

    private final CalendarService calendars;

    public CalendarController(CalendarService calendars) {
        this.calendars = calendars;
    }

    @GetMapping("/calendars")
    String list(@AuthenticationPrincipal ItineraryPrincipal principal, Model model) {
        model.addAttribute("me", principal);
        model.addAttribute("calendars", calendars.calendarList(principal.getUserId()));
        model.addAttribute("invitations", calendars.pendingInvitations(principal.getUserId()));
        return "calendars";
    }

    @PostMapping("/calendars")
    String create(@AuthenticationPrincipal ItineraryPrincipal principal, @RequestParam String name,
                  @RequestParam String color, RedirectAttributes redirect) {
        try {
            Calendar created = calendars.createSharedCalendar(principal.getUserId(), name, color);
            return "redirect:/calendars/" + created.getId();
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/calendars";
        }
    }

    @GetMapping("/calendars/{id}")
    String settings(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id, Model model) {
        model.addAttribute("me", principal);
        model.addAttribute("details", calendars.details(id, principal.getUserId()));
        // 邀請與變更權限時可選的角色,不含擁有者。
        model.addAttribute("roles", new CalendarRole[] {
                CalendarRole.EDITOR, CalendarRole.VIEWER, CalendarRole.FREE_BUSY});
        return "calendar-settings";
    }

    @PostMapping("/calendars/{id}")
    String update(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                  @RequestParam String name, @RequestParam String color, RedirectAttributes redirect) {
        return attempt(redirect, "/calendars/" + id,
                () -> calendars.updateCalendar(id, principal.getUserId(), name, color));
    }

    @PostMapping("/calendars/{id}/delete")
    String delete(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                  RedirectAttributes redirect) {
        try {
            calendars.deleteCalendar(id, principal.getUserId());
            return "redirect:/calendars";
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/calendars/" + id;
        }
    }

    @PostMapping("/calendars/{id}/invitations")
    String invite(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                  @RequestParam String email, @RequestParam CalendarRole role, RedirectAttributes redirect) {
        return attempt(redirect, "/calendars/" + id,
                () -> calendars.invite(id, principal.getUserId(), email, role));
    }

    @PostMapping("/calendars/{id}/invitations/{invitationId}/delete")
    String cancelInvitation(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                            @PathVariable Long invitationId, RedirectAttributes redirect) {
        return attempt(redirect, "/calendars/" + id,
                () -> calendars.cancelInvitation(id, invitationId, principal.getUserId()));
    }

    @PostMapping("/calendars/{id}/members/{memberId}")
    String changeRole(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                      @PathVariable Long memberId, @RequestParam CalendarRole role, RedirectAttributes redirect) {
        return attempt(redirect, "/calendars/" + id,
                () -> calendars.changeRole(id, memberId, principal.getUserId(), role));
    }

    /** 移除成員,或成員自己退出(此時回到行事曆清單,因為已經看不到這個行事曆了)。 */
    @PostMapping("/calendars/{id}/members/{memberId}/delete")
    String removeMember(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                        @PathVariable Long memberId, @RequestParam(defaultValue = "false") boolean leaving,
                        RedirectAttributes redirect) {
        return attempt(redirect, leaving ? "/calendars" : "/calendars/" + id,
                () -> calendars.removeMember(id, memberId, principal.getUserId()));
    }

    @PostMapping("/calendars/{id}/preferences")
    String preferences(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                       @RequestParam(defaultValue = "false") boolean visible,
                       @RequestParam(defaultValue = "") String colorOverride, RedirectAttributes redirect) {
        return attempt(redirect, "/calendars/" + id,
                () -> calendars.setPreferences(id, principal.getUserId(), visible, colorOverride));
    }

    /** 側欄的勾選框:切換這個行事曆要不要疊加顯示,然後回到原本的檢視與日期。 */
    @PostMapping("/calendars/{id}/visible")
    String toggleVisible(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                         @RequestParam(defaultValue = "false") boolean visible,
                         @RequestParam(defaultValue = "month") String view,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        calendars.setVisible(id, principal.getUserId(), visible);
        String safeView = "week".equals(view) || "day".equals(view) ? view : "month";
        return "redirect:/?view=" + safeView + (date == null ? "" : "&date=" + date);
    }

    @PostMapping("/invitations/{id}/accept")
    String accept(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id) {
        calendars.acceptInvitation(id, principal.getUserId());
        return "redirect:/calendars";
    }

    @PostMapping("/invitations/{id}/decline")
    String decline(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id) {
        calendars.declineInvitation(id, principal.getUserId());
        return "redirect:/calendars";
    }

    /** 執行動作;輸入不合規格時把訊息帶回原頁面顯示,而不是丟出錯誤頁。 */
    private static String attempt(RedirectAttributes redirect, String back, Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + back;
    }
}
