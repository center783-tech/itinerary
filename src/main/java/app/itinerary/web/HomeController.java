package app.itinerary.web;

import app.itinerary.booking.BookingService;
import app.itinerary.calendar.CalendarService;
import app.itinerary.calendar.DayView;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.Occurrence;
import app.itinerary.security.ItineraryPrincipal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class HomeController {

    private static final String WEEKDAY_NAMES = "日一二三四五六";

    private final CalendarService calendarService;
    private final EventService eventService;
    private final ZoneId zone;
    private final BookingService bookingService;

    public HomeController(CalendarService calendarService, EventService eventService, ZoneId zone,
                          BookingService bookingService) {
        this.bookingService = bookingService;
        this.calendarService = calendarService;
        this.eventService = eventService;
        this.zone = zone;
    }

    @GetMapping("/")
    String home(@AuthenticationPrincipal ItineraryPrincipal principal,
                @RequestParam(defaultValue = "month") String view,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                Model model) {
        LocalDate today = LocalDate.now(zone);
        LocalDate day = date != null ? date : today;
        String mode = normalizeView(view);

        // first..last 是這個檢視要畫出的第一天與最後一天。
        // 月檢視會多畫前後幾天(補滿第一週與最後一週,週日為一週的開頭);
        // prev/next 是「上一個/下一個」按鈕要跳到的日期。
        LocalDate first;
        LocalDate last;
        switch (mode) {
            case "week" -> {
                first = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
                last = first.plusDays(6);
                model.addAttribute("prevDate", day.minusWeeks(1));
                model.addAttribute("nextDate", day.plusWeeks(1));
                model.addAttribute("title", weekTitle(first, last));
            }
            case "day" -> {
                first = day;
                last = day;
                model.addAttribute("prevDate", day.minusDays(1));
                model.addAttribute("nextDate", day.plusDays(1));
                model.addAttribute("title", "%d 年 %d 月 %d 日(週%s)".formatted(
                        day.getYear(), day.getMonthValue(), day.getDayOfMonth(), weekdayName(day)));
            }
            default -> {
                LocalDate monthStart = day.withDayOfMonth(1);
                first = monthStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
                last = day.with(TemporalAdjusters.lastDayOfMonth()).with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
                model.addAttribute("prevDate", monthStart.minusMonths(1));
                model.addAttribute("nextDate", monthStart.plusMonths(1));
                model.addAttribute("title", "%d 年 %d 月".formatted(day.getYear(), day.getMonthValue()));
            }
        }

        // 側欄取消勾選的預約頁,它的預約活動不畫在日曆上(只是畫面,資料還在)。
        java.util.Set<Long> hiddenEvents = bookingService.hiddenEventIds(principal.getUserId());
        List<Occurrence> occurrences = new ArrayList<>(eventService.occurrences(principal.getUserId(), first, last).stream()
                .filter(o -> !hiddenEvents.contains(o.eventId())).toList());
        // 自己預約別人的預約頁:這些預約也要看得到(只讀)。如果預約的活動本來就在自己看得到的行事曆上
        // (例如預約自己的預約頁),就不要重複畫。
        java.util.Set<Long> shownEvents = new java.util.HashSet<>();
        occurrences.forEach(o -> shownEvents.add(o.eventId()));
        bookingService.myBookingOccurrences(principal.getUserId(), first, last).stream()
                .filter(o -> !shownEvents.contains(o.eventId()) && !hiddenEvents.contains(o.eventId()))
                .forEach(occurrences::add);
        occurrences.sort(java.util.Comparator.comparing(Occurrence::allDay).reversed()
                .thenComparing(o -> o.start().toInstant())
                .thenComparing(Occurrence::title));
        // 一次查出整段範圍的場次,再分配到每一天的格子,避免每一天各查一次資料庫。
        List<DayView> days = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            days.add(DayView.of(d, d.getMonthValue() == day.getMonthValue(), today, occurrences));
        }

        model.addAttribute("me", principal);
        model.addAttribute("calendars", calendarService.calendarList(principal.getUserId()));
        model.addAttribute("bookingPages", bookingService.pagesOf(principal.getUserId()));
        model.addAttribute("hiddenBookingPages", bookingService.hiddenPageIds(principal.getUserId()));
        model.addAttribute("invitationCount", calendarService.pendingInvitations(principal.getUserId()).size());
        model.addAttribute("canCreate", !eventService.editableCalendars(principal.getUserId()).isEmpty());
        model.addAttribute("view", mode);
        model.addAttribute("date", day);
        model.addAttribute("today", today);
        model.addAttribute("days", days);
        // 月檢視的格子要按「一週一列」排,每 7 天切成一列(範圍起點是週日,一定整除)。
        model.addAttribute("weeks", IntStream.range(0, days.size() / 7)
                .mapToObj(w -> days.subList(w * 7, w * 7 + 7)).toList());
        model.addAttribute("weekdayNames", WEEKDAY_NAMES.chars().mapToObj(c -> String.valueOf((char) c)).toList());
        model.addAttribute("hours", IntStream.range(0, 24).boxed().toList());
        return "index";
    }

    private static String normalizeView(String view) {
        return "week".equals(view) || "day".equals(view) ? view : "month";
    }

    /** DayOfWeek 的 1 是週一、7 是週日;對 7 取餘數後 0 = 週日、1 = 週一……,剛好對上「日一二三四五六」。 */
    private static String weekdayName(LocalDate date) {
        return String.valueOf(WEEKDAY_NAMES.charAt(date.getDayOfWeek().getValue() % 7));
    }

    private static String weekTitle(LocalDate first, LocalDate last) {
        String start = "%d 年 %d 月 %d 日".formatted(first.getYear(), first.getMonthValue(), first.getDayOfMonth());
        String end = first.getYear() == last.getYear()
                ? "%d 月 %d 日".formatted(last.getMonthValue(), last.getDayOfMonth())
                : "%d 年 %d 月 %d 日".formatted(last.getYear(), last.getMonthValue(), last.getDayOfMonth());
        return start + " – " + end;
    }
}
