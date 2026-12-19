package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;

import app.itinerary.booking.Booking;
import app.itinerary.booking.BookingPage;
import app.itinerary.booking.BookingService;
import app.itinerary.booking.BookingService.PageCommand;
import app.itinerary.booking.BookingWindow;
import app.itinerary.calendar.CalendarService;
import app.itinerary.push.PushService;
import app.itinerary.user.AppUser;
import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 通知只在交易「提交之後」才送,所以這個測試刻意不加 @Transactional:
 * 一旦整個測試包在一個交易裡,事件永遠等不到提交,就測不到了。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PushTestConfig.class)
class BookingNotificationTest {

    private static final LocalDate TOMORROW = LocalDate.now(ZoneId.of("Asia/Taipei")).plusDays(1);

    @Autowired UserService users;
    @Autowired CalendarService calendars;
    @Autowired BookingService bookings;
    @Autowired PushService push;
    @Autowired RecordingPushSender sender;

    @BeforeEach
    void clear() {
        sender.reset();
    }

    private BookingPage pageFor(AppUser owner) {
        Long calendarId = calendars.calendarList(owner.getId()).getFirst().getCalendar().getId();
        List<BookingWindow> everyDay = IntStream.rangeClosed(1, 7)
                .mapToObj(d -> new BookingWindow(d, LocalTime.of(9, 0), LocalTime.of(10, 0))).toList();
        return bookings.createPage(owner.getId(), new PageCommand(calendarId, "三十分鐘聊聊", null, 0, 30, true, everyDay));
    }

    @Test
    void ownerGetsAPushWhenSomeoneBooksAndWhenTheyCancel() {
        AppUser owner = users.register("notif.owner" + System.nanoTime() + "@example.com", "secret-pass", "主人", UserRole.CREATOR);
        push.subscribe(owner.getId(), "https://fcm.googleapis.com/fcm/send/n" + System.nanoTime(),
                PushServiceTest.validPublicKey(), PushServiceTest.validAuth());
        BookingPage page = pageFor(owner);

        Booking booking = bookings.book(page.getSlug(), TOMORROW.atTime(9, 0), "小華", "hua@example.com", null);

        assertThat(sender.sent()).singleElement().satisfies(s -> assertThat(s.payload())
                .contains("新的預約:小華").contains("三十分鐘聊聊").contains("09:00–10:00")
                .contains("\"url\":\"/booking/" + page.getId() + "\""));

        sender.reset();
        bookings.cancel(booking.getCancelToken());
        assertThat(sender.sent()).singleElement()
                .satisfies(s -> assertThat(s.payload()).contains("預約已取消:小華"));
    }

    @Test
    void aFailedBookingSendsNothing() {
        AppUser owner = users.register("notif.fail" + System.nanoTime() + "@example.com", "secret-pass", "主人", UserRole.CREATOR);
        push.subscribe(owner.getId(), "https://fcm.googleapis.com/fcm/send/f" + System.nanoTime(),
                PushServiceTest.validPublicKey(), PushServiceTest.validAuth());
        BookingPage page = pageFor(owner);

        // 不是預約點的時間:預約失敗、交易回復,不該通知。
        try {
            bookings.book(page.getSlug(), TOMORROW.atTime(13, 0), "壞人", "x@example.com", null);
        } catch (BookingService.SlotUnavailableException expected) {
            // 預期的失敗
        }

        assertThat(sender.sent()).isEmpty();
    }

    @Test
    void aBrokenPushDoesNotBreakTheBooking() {
        AppUser owner = users.register("notif.broken" + System.nanoTime() + "@example.com", "secret-pass", "主人", UserRole.CREATOR);
        push.subscribe(owner.getId(), "https://fcm.googleapis.com/fcm/send/b" + System.nanoTime(),
                PushServiceTest.validPublicKey(), PushServiceTest.validAuth());
        BookingPage page = pageFor(owner);
        sender.answer(app.itinerary.push.PushSender.Result.FAILED);

        Booking booking = bookings.book(page.getSlug(), TOMORROW.atTime(9, 0), "小明", "ming@example.com", null);

        assertThat(booking.getId()).isNotNull();
    }
}