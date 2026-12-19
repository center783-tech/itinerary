package app.itinerary.push;

import app.itinerary.booking.BookingChanged;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 預約成立或被預約者取消時,推播通知預約頁的主人。 */
@Component
class BookingPushNotifier {

    private static final Logger log = LoggerFactory.getLogger(BookingPushNotifier.class);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("M/d HH:mm");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final PushService push;
    private final ZoneId zone;

    BookingPushNotifier(PushService push, ZoneId zone) {
        this.push = push;
        this.zone = zone;
    }

    // AFTER_COMMIT:預約真的寫進資料庫之後才通知。通知失敗只記錄,絕不能讓已經成立的預約變成失敗。
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onBookingChanged(BookingChanged event) {
        try {
            String when = event.start().atZone(zone).format(DAY_TIME) + "–" + event.end().atZone(zone).format(TIME);
            boolean created = event.kind() == BookingChanged.Kind.CREATED;
            push.notify(event.ownerId(), new PushService.Message(
                    (created ? "新的預約:" : "預約已取消:") + event.bookerName(),
                    event.pageTitle() + " · " + when + (event.slotCount() > 1 ? "(" + event.slotCount() + " 個預約點)" : ""),
                    "/booking/" + event.pageId(),
                    "booking-" + event.pageId() + "-" + event.start().getEpochSecond()));
        } catch (RuntimeException e) {
            log.warn("預約通知失敗", e);
        }
    }
}