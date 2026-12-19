package app.itinerary.calendar;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 把一筆活動(可能會重複)展開成某段時間內實際會發生的場次。
 * 重複活動在資料庫只存一筆,每次查詢時才在這裡算出來,所以不用預先產生一堆資料列。
 */
public final class EventExpander {

    /** 安全上限:資料異常時也不會算個沒完。 */
    private static final int MAX_OCCURRENCES = 1000;

    public record Span(ZonedDateTime start, ZonedDateTime end) {
    }

    private EventExpander() {
    }

    /** 與 [from, to) 有重疊的場次,時間以活動自己的時區表示。 */
    public static List<Span> expand(Event event, Instant from, Instant to) {
        ZoneId zone = event.zone();
        ZonedDateTime start = event.getStartAt().atZone(zone);
        ZonedDateTime end = event.getEndAt().atZone(zone);
        List<Span> spans = new ArrayList<>();

        // 不重複的活動:只有一場,重疊才算。
        if (!event.isRecurring()) {
            if (start.toInstant().isBefore(to) && end.toInstant().isAfter(from)) {
                spans.add(new Span(start, end));
            }
            return spans;
        }

        ChronoUnit unit = event.getRecurrenceFreq().unit();
        int interval = Math.max(1, event.getRecurrenceInterval());
        // 一般活動用「實際經過的時間長度」;全天活動用「跨幾個日曆天」。
        // 兩者不能混用,不然遇到夏令時間(一天不是 24 小時)全天活動的結束日會差一天。
        Duration duration = Duration.between(start, end);
        long allDayLength = ChronoUnit.DAYS.between(start.toLocalDate(), end.toLocalDate());
        LocalDate until = event.getRecurrenceUntil();

        // 直接跳到查詢範圍附近,不從第一場一路數過來:
        // 例如五年前開始的每日活動,不必先算過 1800 場才到今天。
        // elapsed / interval 是「到查詢起點已經過了幾輪」,再退一輪當緩衝,
        // 因為第 n 場可能在起點之前開始、但延續到起點之後才結束。
        long elapsed = unit.between(start, from.atZone(zone));
        long n = Math.max(0, elapsed / interval - 1);

        for (int i = 0; i < MAX_OCCURRENCES; i++, n++) {
            // 每一場都從「第一場」往後推 n * interval 個單位,而不是從上一場累加。
            // 這樣每月 31 號的活動遇到 2 月被壓成 28 號之後,3 月仍會回到 31 號,不會一路停在 28。
            // ZonedDateTime.plus 以當地日期推算,所以夏令時間前後每場仍在同一個當地時刻。
            ZonedDateTime occurrenceStart = start.plus(n * interval, unit);
            if (until != null && occurrenceStart.toLocalDate().isAfter(until)) {
                break;
            }
            if (!occurrenceStart.toInstant().isBefore(to)) {
                break; // 之後的場次只會更晚
            }
            ZonedDateTime occurrenceEnd = event.isAllDay()
                    ? occurrenceStart.toLocalDate().plusDays(allDayLength).atStartOfDay(zone)
                    : occurrenceStart.plus(duration);
            // 跳到附近時,前面幾場可能已經結束在範圍之前,要略過。
            if (occurrenceEnd.toInstant().isAfter(from)) {
                spans.add(new Span(occurrenceStart, occurrenceEnd));
            }
        }
        return spans;
    }
}
