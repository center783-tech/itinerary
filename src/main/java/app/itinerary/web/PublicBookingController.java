package app.itinerary.web;

import app.itinerary.booking.Booking;
import app.itinerary.booking.BookingPage;
import app.itinerary.booking.BookingService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.stream.IntStream;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 不需登入的預約畫面:挑時段、填資料、預約完成與取消。 */
@Controller
public class PublicBookingController {

    /** 一頁顯示幾天的時段。 */
    private static final int DAYS_PER_PAGE = 14;

    private final BookingService bookings;
    private final Clock clock;
    private final ZoneId zone;

    public PublicBookingController(BookingService bookings, Clock clock, ZoneId zone) {
        this.bookings = bookings;
        this.clock = clock;
        this.zone = zone;
    }

    @GetMapping("/book/{slug}")
    String page(@PathVariable String slug,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                @RequestParam(defaultValue = "1") int count,
                Model model) {
        BookingPage page = bookings.findPublic(slug);
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate start = from == null || from.isBefore(today) ? today : from;
        LocalDate lastBookable = today.plusDays(page.getDaysAhead());
        // 網址上的需要時段數可能被亂改,夾在 1 到主人設定的上限之間。
        int slotCount = Math.max(1, Math.min(count, page.getMaxSlots()));

        model.addAttribute("page", page);
        model.addAttribute("from", start);
        model.addAttribute("count", slotCount);
        model.addAttribute("counts", IntStream.rangeClosed(1, page.getMaxSlots()).boxed().toList());
        model.addAttribute("days", bookings.daysWithSlots(page, start, DAYS_PER_PAGE, slotCount));
        // 上一頁最多退到今天;下一頁只有在還有可預約日期時才出現。
        model.addAttribute("prev", start.isAfter(today) ? start.minusDays(DAYS_PER_PAGE) : null);
        model.addAttribute("next", start.plusDays(DAYS_PER_PAGE).isAfter(lastBookable) ? null : start.plusDays(DAYS_PER_PAGE));
        return "book";
    }

    @GetMapping("/book/{slug}/confirm")
    String confirm(@PathVariable String slug,
                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
                   @RequestParam(defaultValue = "1") int count,
                   Model model, RedirectAttributes redirect) {
        BookingPage page = bookings.findPublic(slug);
        var slot = count < 1 || count > page.getMaxSlots() ? Optional.<BookingService.Slot>empty()
                : bookings.findSlot(page, start, count);
        if (slot.isEmpty()) {
            redirect.addFlashAttribute("error", "這個時段已經無法預約,請重新選擇");
            return "redirect:/book/" + slug;
        }
        model.addAttribute("page", page);
        model.addAttribute("slot", slot.get());
        model.addAttribute("start", start);
        model.addAttribute("count", count);
        model.addAttribute("minutes", Duration.between(slot.get().start(), slot.get().end()).toMinutes());
        return "book-confirm";
    }

    @PostMapping("/book/{slug}")
    String submit(@PathVariable String slug,
                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
                  @RequestParam(defaultValue = "1") int count,
                  @RequestParam String name, @RequestParam String email,
                  @RequestParam(defaultValue = "") String note,
                  @RequestParam(defaultValue = "") String website,
                  RedirectAttributes redirect) {
        // 「website」是人看不到的陷阱欄位;只有機器人會填。假裝處理完但什麼都不建立。
        if (!website.isBlank()) {
            return "redirect:/book/" + slug;
        }
        try {
            Booking booking = bookings.book(slug, start, count, name, email, note);
            return "redirect:/booked/" + booking.getCancelToken();
        } catch (IllegalArgumentException e) {
            // 姓名或 Email 填錯:留在確認頁讓對方改,時段仍然有效。
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/book/" + slug + "/confirm?start=" + start + "&count=" + count;
        } catch (BookingService.SlotUnavailableException | DataIntegrityViolationException e) {
            // 時段被搶走(包含同時按下的情況,後到的人會撞到資料庫唯一鍵)。
            redirect.addFlashAttribute("error", "這個時段剛剛被預約走了,請重新選擇");
            return "redirect:/book/" + slug;
        }
    }

    @GetMapping("/booked/{token}")
    String booked(@PathVariable String token, Model model) {
        Booking booking = bookings.findByToken(token);
        model.addAttribute("booking", booking);
        model.addAttribute("page", booking.getPage());
        model.addAttribute("start", ZonedDateTime.ofInstant(booking.getStartAt(), zone));
        model.addAttribute("end", ZonedDateTime.ofInstant(booking.getEndAt(), zone));
        model.addAttribute("count", booking.getSlotCount());
        return "booked";
    }

    @PostMapping("/booked/{token}/cancel")
    String cancel(@PathVariable String token, Model model, RedirectAttributes redirect) {
        Booking booking = bookings.findByToken(token);
        try {
            bookings.cancel(token);
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/booked/" + token;
        }
        model.addAttribute("page", booking.getPage());
        return "booked-cancelled";
    }
}
