package app.itinerary.web;

import app.itinerary.booking.Booking;
import app.itinerary.booking.BookingPage;
import app.itinerary.booking.BookingService;
import app.itinerary.security.ItineraryPrincipal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 預約者的畫面:挑時段、確認、預約完成與取消。都要登入;預約者的姓名與 Email 取自帳號,
 * 每個帳號在一個預約頁最多能有幾筆尚未結束的預約由預約頁設定。一次預約一個預約點。
 */
@Controller
public class PublicBookingController {

    /** 一頁顯示幾天的時段。 */
    private static final int DAYS_PER_PAGE = 14;

    private final BookingService bookings;
    private final Clock clock;
    private final ZoneId zone;

    /** 預約頁上「你的預約」的一筆。 */
    public record MyBooking(String token, ZonedDateTime start, ZonedDateTime end) {
    }

    public PublicBookingController(BookingService bookings, Clock clock, ZoneId zone) {
        this.bookings = bookings;
        this.clock = clock;
        this.zone = zone;
    }

    @GetMapping("/book/{slug}")
    String page(@PathVariable String slug,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                @AuthenticationPrincipal ItineraryPrincipal me,
                Model model) {
        BookingPage page = bookings.findPublic(slug);
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate start = from == null || from.isBefore(today) ? today : from;
        LocalDate lastBookable = today.plusDays(page.getDaysAhead());
        List<Booking> mine = bookings.myUpcoming(page, me.getUserId());
        boolean limitReached = mine.size() >= page.getPerUserLimit();

        model.addAttribute("page", page);
        model.addAttribute("from", start);
        model.addAttribute("mine", mine.stream()
                .map(b -> new MyBooking(b.getCancelToken(), ZonedDateTime.ofInstant(b.getStartAt(), zone),
                        ZonedDateTime.ofInstant(b.getEndAt(), zone)))
                .toList());
        model.addAttribute("limitReached", limitReached);
        // 已達上限就不列時段,避免挑了才被拒絕。
        model.addAttribute("days", limitReached ? List.of() : bookings.daysWithSlots(page, start, DAYS_PER_PAGE, 1));
        // 前後翻頁只在那邊真的還有空位時才出現(都沒有就整個不顯示),按下去直接跳到有空位的那一天。
        LocalDate windowEnd = start.plusDays(DAYS_PER_PAGE - 1L);
        model.addAttribute("to", windowEnd.isAfter(lastBookable) ? lastBookable : windowEnd);
        LocalDate prev = null;
        LocalDate next = null;
        if (!limitReached) {
            if (start.isAfter(today) && !bookings.slots(page, today, start.minusDays(1)).isEmpty()) {
                LocalDate back = start.minusDays(DAYS_PER_PAGE);
                prev = back.isBefore(today) ? today : back;
            }
            if (!windowEnd.isAfter(lastBookable)) {
                next = bookings.slots(page, windowEnd.plusDays(1), lastBookable).stream()
                        .findFirst().map(s -> s.start().toLocalDate()).orElse(null);
            }
        }
        model.addAttribute("prev", prev);
        model.addAttribute("next", next);
        return "book";
    }

    @GetMapping("/book/{slug}/confirm")
    String confirm(@PathVariable String slug,
                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
                   @AuthenticationPrincipal ItineraryPrincipal me,
                   Model model, RedirectAttributes redirect) {
        BookingPage page = bookings.findPublic(slug);
        if (bookings.myUpcoming(page, me.getUserId()).size() >= page.getPerUserLimit()) {
            redirect.addFlashAttribute("error", new BookingService.BookingLimitReachedException(page.getPerUserLimit()).getMessage());
            return "redirect:/book/" + slug;
        }
        var slot = bookings.findSlot(page, start);
        if (slot.isEmpty()) {
            redirect.addFlashAttribute("error", "這個時段已經無法預約,請重新選擇");
            return "redirect:/book/" + slug;
        }
        model.addAttribute("page", page);
        model.addAttribute("slot", slot.get());
        model.addAttribute("start", start);
        model.addAttribute("me", me);
        return "book-confirm";
    }

    @PostMapping("/book/{slug}")
    String submit(@PathVariable String slug,
                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
                  @RequestParam(defaultValue = "") String note,
                  @AuthenticationPrincipal ItineraryPrincipal me,
                  RedirectAttributes redirect) {
        try {
            Booking booking = bookings.bookForUser(slug, start, me.getUserId(), note);
            return "redirect:/booked/" + booking.getCancelToken();
        } catch (BookingService.BookingLimitReachedException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/book/" + slug;
        } catch (IllegalArgumentException e) {
            // 備註太長等:留在確認頁讓對方改,時段仍然有效。
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/book/" + slug + "/confirm?start=" + start;
        } catch (BookingService.SlotUnavailableException | DataIntegrityViolationException e) {
            // 時段被搶走(包含同時按下的情況,後到的人會撞到資料庫唯一鍵)。
            redirect.addFlashAttribute("error", "這個時段剛剛被預約走了,請重新選擇");
            return "redirect:/book/" + slug;
        }
    }

    @GetMapping("/booked/{token}")
    String booked(@PathVariable String token, @AuthenticationPrincipal ItineraryPrincipal me, Model model) {
        Booking booking = visibleBooking(token, me);
        model.addAttribute("booking", booking);
        model.addAttribute("page", booking.getPage());
        model.addAttribute("start", ZonedDateTime.ofInstant(booking.getStartAt(), zone));
        model.addAttribute("end", ZonedDateTime.ofInstant(booking.getEndAt(), zone));
        model.addAttribute("count", booking.getSlotCount());
        return "booked";
    }

    /** 日曆上點「預約的活動」時彈出視窗用的內容(只有 HTML 片段)。權限與預約完成頁相同。 */
    @GetMapping("/booked/{token}/panel")
    String panel(@PathVariable String token, @AuthenticationPrincipal ItineraryPrincipal me, Model model) {
        return panelOf(visibleBooking(token, me), model);
    }

    /** 視窗裡修改預約的說明(備註)。存好後回傳更新後的視窗內容;太長等錯誤也留在視窗裡顯示。 */
    @PostMapping("/booked/{token}/note")
    String note(@PathVariable String token, @AuthenticationPrincipal ItineraryPrincipal me,
                @RequestParam(defaultValue = "") String note, Model model) {
        visibleBooking(token, me);
        try {
            Booking booking = bookings.updateNote(token, note);
            model.addAttribute("saved", true);
            return panelOf(booking, model);
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
            model.addAttribute("draft", note);
            return panelOf(bookings.findByToken(token), model);
        }
    }

    private String panelOf(Booking booking, Model model) {
        model.addAttribute("booking", booking);
        model.addAttribute("page", booking.getPage());
        model.addAttribute("start", ZonedDateTime.ofInstant(booking.getStartAt(), zone));
        model.addAttribute("end", ZonedDateTime.ofInstant(booking.getEndAt(), zone));
        return "booked-panel :: panel";
    }

    @PostMapping("/booked/{token}/cancel")
    String cancel(@PathVariable String token, @AuthenticationPrincipal ItineraryPrincipal me,
                  Model model, RedirectAttributes redirect) {
        Booking booking = visibleBooking(token, me);
        try {
            bookings.cancel(token);
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/booked/" + token;
        }
        model.addAttribute("page", booking.getPage());
        return "booked-cancelled";
    }

    /** 預約者本人、預約頁建立者或共用編輯者才看得到;舊的匿名預約(沒有帳號)仍然靠代號。別人一律當作不存在。 */
    private Booking visibleBooking(String token, ItineraryPrincipal me) {
        Booking booking = bookings.findByToken(token);
        Long booker = booking.getBookerUserId();
        boolean allowed = booker == null || booker.equals(me.getUserId())
                || bookings.canManage(booking.getPage(), me.getUserId());
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return booking;
    }
}
