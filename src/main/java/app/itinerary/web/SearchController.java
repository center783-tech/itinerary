package app.itinerary.web;

import app.itinerary.booking.BookingService;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.Occurrence;
import app.itinerary.security.ItineraryPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 日曆搜尋(/search):行事曆上的活動(見 {@link EventService#search})加上「預約的活動」。
 * 預約的活動沿用日曆畫面的規則({@link BookingService#bookingOccurrences}:預約者看到預約頁名稱、
 * 預約頁主人與共用編輯者看到預約者姓名,不顯示「預約:」),同一筆預約已經以行事曆活動出現就不再重複列。
 */
@Controller
public class SearchController {

    /** 搜尋字串最多幾個字。 */
    static final int MAX_QUERY = 100;
    /** 預約的活動往前、往後各找多少天(預約頁本來就只開放未來幾週)。 */
    private static final int BOOKING_DAYS = 366;

    private final EventService events;
    private final BookingService bookings;
    private final Clock clock;
    private final ZoneId zone;

    public SearchController(EventService events, BookingService bookings, Clock clock, ZoneId zone) {
        this.events = events;
        this.bookings = bookings;
        this.clock = clock;
        this.zone = zone;
    }

    @GetMapping("/search")
    String search(@AuthenticationPrincipal ItineraryPrincipal me, @RequestParam(required = false) String q, Model model) {
        String query = q == null ? "" : q.strip();
        if (query.length() > MAX_QUERY) {
            query = query.substring(0, MAX_QUERY);
        }
        model.addAttribute("me", me);
        model.addAttribute("q", query);
        if (query.isEmpty()) {
            model.addAttribute("results", List.of());
            return "search";
        }

        List<Occurrence> results = new ArrayList<>(events.search(me.getUserId(), query));
        Set<Long> shown = new HashSet<>();
        results.forEach(o -> shown.add(o.eventId()));
        String lower = query.toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.now(clock.withZone(zone));
        for (Occurrence o : bookings.bookingOccurrences(me.getUserId(), today.minusDays(BOOKING_DAYS),
                today.plusDays(BOOKING_DAYS))) {
            if (!shown.contains(o.eventId()) && (EventService.containsIgnoreCase(o.title(), lower)
                    || EventService.containsIgnoreCase(o.location(), lower))) {
                results.add(o);
                shown.add(o.eventId());
            }
        }
        Instant now = clock.instant();
        results.sort(EventService.searchOrder(now));
        boolean truncated = results.size() > EventService.MAX_SEARCH_RESULTS;
        model.addAttribute("results", truncated ? results.subList(0, EventService.MAX_SEARCH_RESULTS) : results);
        model.addAttribute("truncated", truncated);
        model.addAttribute("now", now);
        return "search";
    }
}
