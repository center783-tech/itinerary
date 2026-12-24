package app.itinerary.web;

import app.itinerary.booking.Booking;
import app.itinerary.booking.BookingPage;
import app.itinerary.booking.BookingService;
import app.itinerary.booking.ScheduleMode;
import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.EventService;
import app.itinerary.security.ItineraryPrincipal;
import app.itinerary.user.AppUser;
import app.itinerary.user.UserService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** 預約頁建立者與共用編輯者的管理畫面(需要登入)。對外的預約畫面在 {@link PublicBookingController}。 */
@Controller
public class BookingAdminController {

    private final BookingService bookings;
    private final EventService events;
    private final Clock clock;
    private final ZoneId zone;
    private final UserService users;

    public BookingAdminController(BookingService bookings, EventService events, Clock clock, ZoneId zone,
                                  UserService users) {
        this.users = users;
        this.bookings = bookings;
        this.events = events;
        this.clock = clock;
        this.zone = zone;
    }

    /** 首頁側欄的勾選框:切換這個預約頁的預約活動要不要顯示在日曆上,然後回到原本的檢視與日期。 */
    @PostMapping("/booking/{id}/visible")
    String toggleVisible(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                         @RequestParam(defaultValue = "false") boolean visible,
                         @RequestParam(defaultValue = "month") String view,
                         @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(
                                 iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date) {
        bookings.setShownOnCalendar(id, principal.getUserId(), visible);
        String safeView = "week".equals(view) || "day".equals(view) ? view : "month";
        return "redirect:/?view=" + safeView + (date == null ? "" : "&date=" + date);
    }

    /** 首頁側欄的色塊:自己看到的這個預約頁的顏色(空白 = 還原預設)。 */
    @PostMapping("/booking/{id}/color")
    String setColor(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                    @RequestParam(defaultValue = "") String color,
                    @RequestParam(defaultValue = "month") String view,
                    @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(
                            iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date) {
        try {
            bookings.setPageColor(id, principal.getUserId(), color);
        } catch (IllegalArgumentException e) {
            // 格式不對就當作沒改,回到原本的畫面
        }
        String safeView = "week".equals(view) || "day".equals(view) ? view : "month";
        return "redirect:/?view=" + safeView + (date == null ? "" : "&date=" + date);
    }

    @GetMapping("/booking")
    String list(@AuthenticationPrincipal ItineraryPrincipal principal, Model model) {
        model.addAttribute("me", principal);
        model.addAttribute("pages", bookings.pagesOf(principal.getUserId()));
        model.addAttribute("baseUrl", baseUrl());
        boolean roleAllows = users.role(principal.getUserId()).canCreateBookingPages();
        model.addAttribute("roleAllowsCreate", roleAllows);
        model.addAttribute("canCreate", roleAllows && !events.editableCalendars(principal.getUserId()).isEmpty());
        return "booking-list";
    }

    @GetMapping("/booking/new")
    String newForm(@AuthenticationPrincipal ItineraryPrincipal principal, Model model) {
        List<CalendarMember> calendars = events.editableCalendars(principal.getUserId());
        if (calendars.isEmpty() || !users.role(principal.getUserId()).canCreateBookingPages()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return form(model, principal, BookingPageForm.defaults(calendars.getFirst().getCalendar().getId()), null, List.of());
    }

    @PostMapping("/booking")
    String create(@AuthenticationPrincipal ItineraryPrincipal principal,
                  @ModelAttribute("form") BookingPageForm form, BindingResult result, Model model) {
        if (!result.hasErrors()) {
            try {
                BookingPage page = bookings.createPage(principal.getUserId(), form.toCommand());
                return "redirect:/booking/" + page.getId();
            } catch (IllegalArgumentException e) {
                result.reject("invalid", e.getMessage());
            }
        } else {
            result.reject("invalid", "有欄位格式不正確,請檢查時間與數字");
        }
        return form(model, principal, form, null, List.of());
    }

    @GetMapping("/booking/{id}")
    String edit(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id, Model model) {
        BookingPage page = bookings.getManageable(id, principal.getUserId());
        return form(model, principal, BookingPageForm.from(page, LocalDate.now(clock.withZone(zone))), page,
                bookings.upcomingBookings(id, principal.getUserId()));
    }

    @PostMapping("/booking/{id}")
    String update(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                  @ModelAttribute("form") BookingPageForm form, BindingResult result, Model model) {
        if (!result.hasErrors()) {
            try {
                bookings.updatePage(id, principal.getUserId(), form.toCommand());
                return "redirect:/booking/" + id + "?saved";
            } catch (IllegalArgumentException e) {
                result.reject("invalid", e.getMessage());
            }
        } else {
            result.reject("invalid", "有欄位格式不正確,請檢查時間與數字");
        }
        return form(model, principal, form, bookings.getManageable(id, principal.getUserId()),
                bookings.upcomingBookings(id, principal.getUserId()));
    }

    @PostMapping("/booking/{id}/delete")
    String delete(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id) {
        bookings.deletePage(id, principal.getUserId());
        return "redirect:/booking";
    }

    @PostMapping("/booking/{id}/bookings/{bookingId}/cancel")
    String cancel(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                  @PathVariable Long bookingId) {
        bookings.cancelByOwner(bookingId, principal.getUserId());
        return "redirect:/booking/" + id;
    }

    @PostMapping("/booking/{id}/editors")
    String addEditor(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                     @RequestParam String email, RedirectAttributes redirect) {
        try {
            AppUser added = bookings.addEditor(id, principal.getUserId(), email);
            redirect.addFlashAttribute("editorMessage", "已加入 " + added.getDisplayName() + " 為共用編輯者");
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("editorError", e.getMessage());
            redirect.addFlashAttribute("editorEmail", email);
        }
        return "redirect:/booking/" + id + "#editors";
    }

    @PostMapping("/booking/{id}/editors/{userId}/remove")
    String removeEditor(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                        @PathVariable Long userId) {
        bookings.removeEditor(id, principal.getUserId(), userId);
        return "redirect:/booking/" + id + "#editors";
    }

    @PostMapping("/booking/{id}/editors/all")
    String allUsersEdit(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                        @RequestParam boolean enabled, RedirectAttributes redirect) {
        bookings.setAllUsersEdit(id, principal.getUserId(), enabled);
        redirect.addFlashAttribute("editorMessage", enabled
                ? "所有帳號(包含之後新增的)現在都是共用編輯者" : "已取消「所有帳號都是共用編輯者」");
        return "redirect:/booking/" + id + "#editors";
    }

    @PostMapping("/booking/{id}/editors/leave")
    String leave(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id) {
        bookings.leaveEditors(id, principal.getUserId());
        return "redirect:/booking";
    }

    private String form(Model model, ItineraryPrincipal principal, BookingPageForm form, BookingPage page,
                        List<Booking> upcoming) {
        form.normalize(); // 驗證失敗重新顯示時,補齊畫面需要的列
        model.addAttribute("me", principal);
        model.addAttribute("form", form);
        model.addAttribute("page", page);
        model.addAttribute("upcoming", upcoming);
        boolean isOwner = page == null || page.getOwner().getId().equals(principal.getUserId());
        model.addAttribute("isOwner", isOwner);
        model.addAttribute("editors", page == null ? List.of() : bookings.editorsOf(page.getId(), principal.getUserId()));
        model.addAttribute("calendars", events.editableCalendars(principal.getUserId()));
        model.addAttribute("baseUrl", baseUrl());
        // 每週模式的每個星期旁邊,列出「最多開放幾天」範圍內預計會有的日期(用表單目前的天數,改了會跟著變)。
        // 今天的預約點開始時間都過了,今天就不列(預約者也已經約不到)。
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(clock.withZone(zone));
        model.addAttribute("weekdayDates", BookingPageForm.weekdayDates(
                now.toLocalDate(), now.toLocalTime(), form.getDaysAhead(), form.getDays()));
        model.addAttribute("today", now.toLocalDate());
        model.addAttribute("nowTime", now.toLocalTime().withSecond(0).withNano(0).toString());
        model.addAttribute("modes", ScheduleMode.values());
        return "booking-form";
    }

    /** 網站的對外網址(含 http/https 與網域),用來顯示可以分享的預約連結。 */
    private static String baseUrl() {
        return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }
}
