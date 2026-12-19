package app.itinerary.web;

import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.RecurrenceFreq;
import app.itinerary.security.ItineraryPrincipal;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

@Controller
@RequestMapping("/events")
public class EventController {

    private final EventService events;
    private final Clock clock;
    private final ZoneId zone;

    public EventController(EventService events, Clock clock, ZoneId zone) {
        this.events = events;
        this.clock = clock;
        this.zone = zone;
    }

    @GetMapping("/new")
    String newForm(@AuthenticationPrincipal ItineraryPrincipal principal,
                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                   Model model) {
        List<CalendarMember> calendars = events.editableCalendars(principal.getUserId());
        if (calendars.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        LocalDateTime now = LocalDateTime.now(clock.withZone(zone));
        // Past days cannot be booked, so a click on one opens the form on today instead.
        LocalDate day = date == null || date.isBefore(now.toLocalDate()) ? now.toLocalDate() : date;
        EventForm form = EventForm.forNewEvent(calendars.getFirst().getCalendar().getId(), day, now);
        return page(model, form, calendars, null, false);
    }

    @PostMapping
    String create(@AuthenticationPrincipal ItineraryPrincipal principal,
                  @Valid @ModelAttribute("form") EventForm form, BindingResult result, Model model) {
        if (!result.hasErrors()) {
            try {
                events.create(principal.getUserId(), form.toCommand());
                return backToCalendar(form);
            } catch (IllegalArgumentException e) {
                result.reject("invalid", e.getMessage());
            }
        }
        return page(model, form, events.editableCalendars(principal.getUserId()), null, false);
    }

    @GetMapping("/{id}")
    String show(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id, Model model) {
        EventService.Access access = events.find(id, principal.getUserId());
        List<CalendarMember> calendars = access.editable() ? events.editableCalendars(principal.getUserId()) : List.of();
        model.addAttribute("calendarName", access.event().getCalendar().getName());
        model.addAttribute("bookingEvent", access.bookingEvent());
        return page(model, EventForm.from(access.event(), zone), calendars, id, !access.editable());
    }

    @PostMapping("/{id}")
    String update(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                  @Valid @ModelAttribute("form") EventForm form, BindingResult result, Model model) {
        if (!result.hasErrors()) {
            try {
                events.update(id, principal.getUserId(), form.toCommand());
                return backToCalendar(form);
            } catch (IllegalArgumentException e) {
                result.reject("invalid", e.getMessage());
            }
        }
        return page(model, form, events.editableCalendars(principal.getUserId()), id, false);
    }

    @PostMapping("/{id}/delete")
    String delete(@AuthenticationPrincipal ItineraryPrincipal principal, @PathVariable Long id,
                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        events.delete(id, principal.getUserId());
        return date == null ? "redirect:/" : "redirect:/?view=month&date=" + date;
    }

    private String page(Model model, EventForm form, List<CalendarMember> calendars, Long eventId, boolean readOnly) {
        model.addAttribute("form", form);
        model.addAttribute("calendars", calendars);
        model.addAttribute("eventId", eventId);
        model.addAttribute("readOnly", readOnly);
        model.addAttribute("freqs", RecurrenceFreq.values());
        if (eventId == null) {
            // 新增活動不能選過去:給表單「今天」與「現在(到分鐘)」當下限(驗證失敗重新顯示時也要有)。
            LocalDateTime now = LocalDateTime.now(clock.withZone(zone));
            model.addAttribute("minDate", now.toLocalDate());
            model.addAttribute("minTime", "%02d:%02d".formatted(now.getHour(), now.getMinute()));
        }
        // 日曆頁用彈出視窗開活動表單:請求帶 X-Dialog 標頭時只回傳表單片段(驗證失敗也是,讓視窗原地顯示錯誤)。
        return isDialogRequest() ? "event :: eventForm" : "event";
    }

    private static boolean isDialogRequest() {
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        return attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servlet
                && servlet.getRequest().getHeader("X-Dialog") != null;
    }

    private static String backToCalendar(EventForm form) {
        return "redirect:/?view=month&date=" + form.getStartDate();
    }
}
