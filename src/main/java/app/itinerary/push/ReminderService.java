package app.itinerary.push;

import app.itinerary.calendar.EventService;
import app.itinerary.calendar.Occurrence;
import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 活動快開始時推播提醒。每分鐘由排程呼叫一次 {@link #tick()}。
 * 只處理「有開啟推播」而且提醒時間大於 0 的使用者,所以沒人用的時候幾乎不花資源。
 */
@Service
public class ReminderService {

    private static final Logger log = LoggerFactory.getLogger(ReminderService.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final PushSubscriptionRepository subscriptions;
    private final AppUserRepository users;
    private final EventService events;
    private final SentReminderRepository sent;
    private final PushService push;
    private final Clock clock;
    private final ZoneId zone;

    public ReminderService(PushSubscriptionRepository subscriptions, AppUserRepository users, EventService events,
                           SentReminderRepository sent, PushService push, Clock clock, ZoneId zone) {
        this.subscriptions = subscriptions;
        this.users = users;
        this.events = events;
        this.sent = sent;
        this.push = push;
        this.clock = clock;
        this.zone = zone;
    }

    /** @return 這一輪送出的提醒數(一則提醒不論送到幾個裝置都算一個) */
    public int tick() {
        Instant now = clock.instant();
        int reminders = 0;
        for (Long userId : subscriptions.findSubscribedUserIds()) {
            int minutes = users.findById(userId).map(AppUser::getReminderMinutes).orElse(0);
            if (minutes > 0) {
                reminders += remind(userId, minutes, now);
            }
        }
        sent.deleteOlderThan(now.minus(Duration.ofDays(2)));
        return reminders;
    }

    /** 提醒這個使用者「現在起 minutes 分鐘內開始」而且還沒提醒過的活動。 */
    private int remind(Long userId, int minutes, Instant now) {
        Instant until = now.plus(Duration.ofMinutes(minutes));
        // 查詢以日為單位:從今天到「提醒範圍結束的那一天」,涵蓋跨午夜的情形。
        LocalDate today = now.atZone(zone).toLocalDate();
        LocalDate lastDay = until.atZone(zone).toLocalDate();
        int count = 0;
        for (Occurrence o : events.occurrences(userId, today, lastDay)) {
            Instant start = o.start().toInstant();
            // 全天活動沒有開始時刻,不提醒;只能看忙碌時段的行事曆看不到內容,也不提醒;
            // 已經開始的不提醒;還沒進入提醒範圍的等之後的輪次。
            if (o.allDay() || o.busyOnly() || start.isBefore(now) || start.isAfter(until)) {
                continue;
            }
            if (sent.existsByUserIdAndEventIdAndOccurrenceStart(userId, o.eventId(), start)) {
                continue;
            }
            try {
                // 先記下「已提醒」再送:就算送的過程失敗,也不會每分鐘重複轟炸;
                // 多部伺服器同時執行時,資料庫的唯一鍵會讓只有一部記錄成功、其他的略過。
                sent.save(new SentReminder(userId, o.eventId(), start, now));
            } catch (DataIntegrityViolationException e) {
                continue;
            }
            push.notify(userId, message(o, now, start));
            count++;
            log.debug("已提醒使用者 {} 活動 {}", userId, o.eventId());
        }
        return count;
    }

    static PushService.Message message(Occurrence o, Instant now, Instant start) {
        long minutesLeft = Math.max(1, Duration.between(now, start).plusSeconds(59).toMinutes());
        String body = o.start().format(TIME) + " 開始(約 " + minutesLeft + " 分鐘後)"
                + (o.location() == null || o.location().isBlank() ? "" : " · " + o.location());
        return new PushService.Message(o.title(), body, "/events/" + o.eventId(),
                "reminder-" + o.eventId() + "-" + start.getEpochSecond());
    }
}