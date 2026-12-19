package app.itinerary.ics;

import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.CalendarMemberRepository;
import app.itinerary.calendar.CalendarRole;
import app.itinerary.calendar.Event;
import app.itinerary.calendar.EventRepository;
import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 產生使用者的 ICS 訂閱內容(RFC 5545),讓 Google 日曆、iPhone 日曆、Outlook 等可以用網址訂閱。
 * 內容和畫面上看到的一致:只包含使用者有勾選顯示的行事曆,只能看忙碌時段的行事曆只輸出「忙碌」。
 */
@Service
public class IcsService {

    private static final DateTimeFormatter UTC_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final String CRLF = "\r\n";

    private final AppUserRepository users;
    private final CalendarMemberRepository members;
    private final EventRepository events;
    private final Clock clock;

    public IcsService(AppUserRepository users, CalendarMemberRepository members, EventRepository events, Clock clock) {
        this.users = users;
        this.members = members;
        this.events = events;
        this.clock = clock;
    }

    /** @throws ResponseStatusException 404,代號不存在(包含已經被重設的舊代號) */
    @Transactional(readOnly = true)
    public String feed(String token) {
        AppUser user = users.findByIcsToken(token).filter(AppUser::isEnabled).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        Map<Long, CalendarMember> visible = new HashMap<>();
        for (CalendarMember m : members.findCalendarListForUser(user.getId())) {
            if (m.isVisible()) {
                visible.put(m.getCalendar().getId(), m);
            }
        }

        StringBuilder out = new StringBuilder();
        line(out, "BEGIN:VCALENDAR");
        line(out, "VERSION:2.0");
        line(out, "PRODID:-//Itinerary//Itinerary//ZH");
        line(out, "CALSCALE:GREGORIAN");
        line(out, "X-WR-CALNAME:" + escape("Itinerary · " + user.getDisplayName()));
        if (!visible.isEmpty()) {
            Instant stamp = clock.instant();
            for (Event event : events.findAllOn(visible.keySet())) {
                appendEvent(out, event, visible.get(event.getCalendar().getId()), stamp);
            }
        }
        line(out, "END:VCALENDAR");
        return out.toString();
    }

    private void appendEvent(StringBuilder out, Event event, CalendarMember member, Instant stamp) {
        boolean busyOnly = member.getRole() == CalendarRole.FREE_BUSY;
        ZoneId zone = event.zone();

        line(out, "BEGIN:VEVENT");
        line(out, "UID:event-" + event.getId() + "@itinerary");
        line(out, "DTSTAMP:" + UTC_TIME.format(stamp));
        if (event.isAllDay()) {
            // 全天活動用「日期」而不是時間點。我們存的結束日本來就是最後一天的隔天(不含),
            // 和 iCalendar 的 DTEND 規則一樣,可以直接用。
            line(out, "DTSTART;VALUE=DATE:" + DATE.format(event.getStartAt().atZone(zone).toLocalDate()));
            line(out, "DTEND;VALUE=DATE:" + DATE.format(event.getEndAt().atZone(zone).toLocalDate()));
        } else {
            line(out, "DTSTART:" + UTC_TIME.format(event.getStartAt()));
            line(out, "DTEND:" + UTC_TIME.format(event.getEndAt()));
        }
        if (event.isRecurring()) {
            line(out, "RRULE:" + rrule(event));
        }
        line(out, "SUMMARY:" + escape(busyOnly ? "忙碌" : event.getTitle()));
        if (!busyOnly && event.getLocation() != null) {
            line(out, "LOCATION:" + escape(event.getLocation()));
        }
        if (!busyOnly && event.getDescription() != null) {
            line(out, "DESCRIPTION:" + escape(event.getDescription()));
        }
        line(out, "CATEGORIES:" + escape(event.getCalendar().getName()));
        line(out, "END:VEVENT");
    }

    /**
     * 把我們的重複規則換成 RRULE。有兩個地方和 iCalendar 的預設行為不同,要特別處理:
     * 我們每月 31 號的活動遇到 2 月會落在月底(28 或 29 號),而 RFC 5545 會直接略過沒有 31 號的月份;
     * 2 月 29 日的每年活動也一樣。所以改用「BYMONTHDAY 候選日 + BYSETPOS=-1(取最後一個有效的)」,
     * 例如 31 號 = 28,29,30,31 裡最後一個存在的那天,結果就和我們畫面上的展開一致。
     */
    public static String rrule(Event event) {
        ZonedDateTime start = event.getStartAt().atZone(event.zone());
        StringBuilder rule = new StringBuilder("FREQ=").append(event.getRecurrenceFreq().name());
        if (event.getRecurrenceInterval() > 1) {
            rule.append(";INTERVAL=").append(event.getRecurrenceInterval());
        }
        switch (event.getRecurrenceFreq()) {
            case MONTHLY -> {
                if (start.getDayOfMonth() > 28) {
                    rule.append(";BYMONTHDAY=").append(candidateDays(start.getDayOfMonth())).append(";BYSETPOS=-1");
                }
            }
            case YEARLY -> {
                if (start.getMonthValue() == 2 && start.getDayOfMonth() == 29) {
                    rule.append(";BYMONTH=2;BYMONTHDAY=28,29;BYSETPOS=-1");
                }
            }
            default -> {
            }
        }
        LocalDate until = event.getRecurrenceUntil();
        if (until != null) {
            if (event.isAllDay()) {
                rule.append(";UNTIL=").append(DATE.format(until));
            } else {
                // 「重複到某天」是指那一天開始的場次還算,所以截止點是那天結束前一秒;
                // 開始時間是時間點的活動,UNTIL 必須也是 UTC 時間點。
                Instant endOfDay = until.plusDays(1).atStartOfDay(event.zone()).toInstant().minusSeconds(1);
                rule.append(";UNTIL=").append(UTC_TIME.format(endOfDay));
            }
        }
        return rule.toString();
    }

    /** 從 28 到 {@code day} 的逗號清單,例如 31 → "28,29,30,31"。 */
    private static String candidateDays(int day) {
        StringBuilder days = new StringBuilder();
        for (int d = 28; d <= day; d++) {
            days.append(d == 28 ? "" : ",").append(d);
        }
        return days.toString();
    }

    /** 文字值的跳脫:反斜線、分號、逗號與換行,依 RFC 5545 第 3.3.11 節。 */
    public static String escape(String text) {
        return text.replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace("\r\n", "\\n")
                .replace("\n", "\\n")
                .replace("\r", "\\n");
    }

    private static void line(StringBuilder out, String content) {
        out.append(fold(content)).append(CRLF);
    }

    /**
     * 一行最多 75 個位元組(不是字元),超過就換行並在下一行開頭加一個空白。
     * 中文一個字佔 3 個位元組,所以要依位元組計算,而且不能把一個字切在中間。
     */
    public static String fold(String content) {
        if (content.getBytes(StandardCharsets.UTF_8).length <= 75) {
            return content;
        }
        StringBuilder out = new StringBuilder();
        int lineBytes = 0;
        for (int i = 0; i < content.length(); ) {
            int codePoint = content.codePointAt(i);
            String ch = new String(Character.toChars(codePoint));
            int size = ch.getBytes(StandardCharsets.UTF_8).length;
            if (lineBytes + size > 75) {
                out.append(CRLF).append(' ');
                lineBytes = 1; // 開頭的那個空白也算一個位元組
            }
            out.append(ch);
            lineBytes += size;
            i += Character.charCount(codePoint);
        }
        return out.toString();
    }
}
