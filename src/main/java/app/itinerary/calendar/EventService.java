package app.itinerary.calendar;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EventService {

    private static final int MAX_INTERVAL = 99;

    private final EventRepository events;
    private final CalendarMemberRepository members;
    private final Clock clock;
    private final ZoneId zone;

    public EventService(EventRepository events, CalendarMemberRepository members, Clock clock, ZoneId zone) {
        this.events = events;
        this.members = members;
        this.clock = clock;
        this.zone = zone;
    }

    /** An event plus what the asking user may do with it. */
    public record Access(Event event, CalendarRole role, boolean bookingEvent) {
        /** 預約產生的活動一律唯讀:要取消請到預約頁,行事曆上的活動才不會和預約不同步。 */
        public boolean editable() {
            return role.canEditEvents() && !bookingEvent;
        }
    }

    /** 預約產生的活動標題開頭的「預約:」(半形或全形冒號、後面的空白一起去掉)。 */
    private static final java.util.regex.Pattern BOOKING_PREFIX = java.util.regex.Pattern.compile("^預約[:：]\\s*");

    /** 只有標題真的以「預約:」開頭才去掉;去掉後變空白就保留原標題,畫面上不會出現沒有名字的項目。 */
    public static String withoutBookingPrefix(String title) {
        String stripped = BOOKING_PREFIX.matcher(title).replaceFirst("");
        return stripped.isBlank() ? title : stripped;
    }

    /** 搜尋最多回幾筆;資料庫先多抓一些,因為預約活動去掉「預約:」後可能就不符合了。 */
    public static final int MAX_SEARCH_RESULTS = 50;
    private static final int SEARCH_FETCH = 200;
    /** 重複活動往後找下一場的範圍;找不到(已經結束)就往前找最後一場。 */
    private static final long SEARCH_AHEAD_DAYS = 2 * 366;
    private static final long SEARCH_BACK_DAYS = 5 * 366;

    private static final String BOOKING_EVENT_LOCKED = "這是預約產生的活動,不能直接修改或刪除,請到預約頁取消預約";

    /**
     * Occurrences on the calendars the user can see, for the days firstDay..lastDay inclusive.
     * Repeats are expanded here, not stored.
     */
    @Transactional(readOnly = true)
    public List<Occurrence> occurrences(Long userId, LocalDate firstDay, LocalDate lastDay) {
        return occurrences(userId, firstDay, lastDay, false);
    }

    /**
     * 給日曆畫面用的場次:預約產生的活動標題去掉開頭的「預約:」,只留活動標題。
     * 資料庫裡存的標題不變,提醒推播、ICS 訂閱與通知(用 {@link #occurrences})仍是原本的標題。
     */
    @Transactional(readOnly = true)
    public List<Occurrence> calendarOccurrences(Long userId, LocalDate firstDay, LocalDate lastDay) {
        return occurrences(userId, firstDay, lastDay, true);
    }

    /**
     * 日曆搜尋:登入者是成員的行事曆上,標題、地點或說明含有 {@code query} 的活動(部分字串、不分大小寫,
     * 在資料庫比對)。「只看忙碌時段」的行事曆不搜:搜得到與否就會洩漏內容。
     * 每個活動回一個代表場次:不重複的就是那一場;重複的取今天之後最近的一場,已經結束的取最後一場。
     * 預約活動的標題照日曆畫面的規則去掉「預約:」,比對也用去掉之後的文字(搜「預約」不會因為前綴而符合)。
     * 排序:還沒結束的依時間由近到遠,已經結束的排在後面、由新到舊。畫面最多顯示 {@value #MAX_SEARCH_RESULTS} 筆。
     */
    @Transactional(readOnly = true)
    public List<Occurrence> search(Long userId, String query) {
        String q = query == null ? "" : query.strip().toLowerCase(java.util.Locale.ROOT);
        if (q.isEmpty()) {
            return List.of();
        }
        Map<Long, CalendarMember> searchable = new HashMap<>();
        for (CalendarMember m : members.findCalendarListForUser(userId)) {
            if (m.getRole() != CalendarRole.FREE_BUSY) {
                searchable.put(m.getCalendar().getId(), m);
            }
        }
        if (searchable.isEmpty()) {
            return List.of();
        }
        List<Event> found = events.search(searchable.keySet(), likePattern(q),
                org.springframework.data.domain.PageRequest.of(0, SEARCH_FETCH));
        java.util.Set<Long> bookingEvents = found.isEmpty() ? java.util.Set.of()
                : new java.util.HashSet<>(events.bookingEventIds(found.stream().map(Event::getId).toList()));
        Instant now = clock.instant();
        List<Occurrence> result = new ArrayList<>();
        for (Event event : found) {
            boolean booking = bookingEvents.contains(event.getId());
            String title = booking ? withoutBookingPrefix(event.getTitle()) : event.getTitle();
            if (!containsIgnoreCase(title, q) && !containsIgnoreCase(event.getLocation(), q)
                    && !containsIgnoreCase(event.getDescription(), q)) {
                continue;
            }
            EventExpander.Span span = representative(event, now);
            if (span == null) {
                continue;
            }
            CalendarMember member = searchable.get(event.getCalendar().getId());
            result.add(new Occurrence(event.getId(), event.getCalendar().getId(), event.getCalendar().getName(),
                    title, event.getLocation(), member.getDisplayColor(), event.isAllDay(),
                    span.start().withZoneSameInstant(zone), span.end().withZoneSameInstant(zone),
                    event.isRecurring(), member.getRole().canEditEvents() && !booking, false));
        }
        // 不在這裡截斷:呼叫端還會合併預約的活動,合併後再取前 MAX_SEARCH_RESULTS 筆
        result.sort(searchOrder(now));
        return result;
    }

    /** 搜尋結果的順序:還沒結束的在前(由近到遠),已經結束的在後(由新到舊)。預約項目合併時也用這個。 */
    public static Comparator<Occurrence> searchOrder(Instant now) {
        return Comparator.<Occurrence, Boolean>comparing(o -> !o.end().toInstant().isAfter(now))
                .thenComparing((a, b) -> a.end().toInstant().isAfter(now)
                        ? a.start().compareTo(b.start()) : b.start().compareTo(a.start()));
    }

    /** 重複活動要顯示哪一場:今天之後(含正在進行)最近的一場;都沒有就是最後一場。 */
    private static EventExpander.Span representative(Event event, Instant now) {
        if (!event.isRecurring()) {
            return new EventExpander.Span(event.getStartAt().atZone(event.zone()), event.getEndAt().atZone(event.zone()));
        }
        List<EventExpander.Span> ahead = EventExpander.expand(event, now, now.plus(java.time.Duration.ofDays(SEARCH_AHEAD_DAYS)));
        if (!ahead.isEmpty()) {
            return ahead.get(0);
        }
        List<EventExpander.Span> past = EventExpander.expand(event, now.minus(java.time.Duration.ofDays(SEARCH_BACK_DAYS)), now);
        return past.isEmpty() ? null : past.get(past.size() - 1);
    }

    public static boolean containsIgnoreCase(String text, String lowerQuery) {
        return text != null && text.toLowerCase(java.util.Locale.ROOT).contains(lowerQuery);
    }

    /** 「部分字串、不分大小寫」的 LIKE 條件;使用者輸入的 % _ 照字面比對,用 ! 跳脫(MySQL 字串會吃掉反斜線)。 */
    private static String likePattern(String lowerQuery) {
        return "%" + lowerQuery.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private List<Occurrence> occurrences(Long userId, LocalDate firstDay, LocalDate lastDay, boolean calendarView) {
        Map<Long, CalendarMember> visible = new HashMap<>();
        for (CalendarMember m : members.findCalendarListForUser(userId)) {
            if (m.isVisible()) {
                visible.put(m.getCalendar().getId(), m);
            }
        }
        if (visible.isEmpty()) {
            return List.of();
        }
        // 查詢範圍是「第一天 00:00 起、最後一天結束止」的半開區間 [from, to)。
        Instant from = firstDay.atStartOfDay(zone).toInstant();
        Instant to = lastDay.plusDays(1).atStartOfDay(zone).toInstant();

        List<Occurrence> result = new ArrayList<>();
        List<Event> candidates = events.findCandidates(visible.keySet(), from, to);
        java.util.Set<Long> bookingEvents = candidates.isEmpty() ? java.util.Set.of()
                : new java.util.HashSet<>(events.bookingEventIds(candidates.stream().map(Event::getId).toList()));
        // 資料庫先粗篩(開始早於範圍結束、且重複或結束晚於範圍開始),重複活動再逐一展開成場次。
        for (Event event : candidates) {
            CalendarMember member = visible.get(event.getCalendar().getId());
            // 只能看忙碌時段的成員:時間照給,但標題與地點換成「忙碌」,不洩漏內容。
            boolean busyOnly = member.getRole() == CalendarRole.FREE_BUSY;
            for (EventExpander.Span span : EventExpander.expand(event, from, to)) {
                ZonedDateTime start = span.start().withZoneSameInstant(zone);
                ZonedDateTime end = span.end().withZoneSameInstant(zone);
                Occurrence occurrence = new Occurrence(
                        event.getId(),
                        event.getCalendar().getId(),
                        event.getCalendar().getName(),
                        busyOnly ? "忙碌"
                                : calendarView && bookingEvents.contains(event.getId())
                                        ? withoutBookingPrefix(event.getTitle()) : event.getTitle(),
                        busyOnly ? null : event.getLocation(),
                        member.getDisplayColor(),
                        event.isAllDay(),
                        start,
                        end,
                        event.isRecurring(),
                        member.getRole().canEditEvents() && !bookingEvents.contains(event.getId()),
                        busyOnly);
                if (occurrence.touchesDays(firstDay, lastDay)) {
                    result.add(occurrence);
                }
            }
        }
        // 排序:全天活動在最前面(Boolean 的 false < true,所以要反過來),
        // 其餘依開始時間,同一時間再依標題,讓畫面順序固定。
        result.sort(Comparator.comparing(Occurrence::allDay).reversed()
                .thenComparing(o -> o.start().toInstant())
                .thenComparing(Occurrence::title));
        return result;
    }

    /** Calendars the user may add events to. */
    @Transactional(readOnly = true)
    public List<CalendarMember> editableCalendars(Long userId) {
        return members.findCalendarListForUser(userId).stream()
                .filter(m -> m.getRole().canEditEvents())
                .toList();
    }

    /**
     * Loads an event the user may open. Calendars they are not on look like they do not exist;
     * free/busy members get no details.
     */
    @Transactional(readOnly = true)
    public Access find(Long eventId, Long userId) {
        Event event = events.findById(eventId).orElseThrow(EventService::notFound);
        CalendarMember member = members.findByCalendarIdAndUserId(event.getCalendar().getId(), userId)
                .orElseThrow(EventService::notFound);
        if (member.getRole() == CalendarRole.FREE_BUSY) {
            throw new AccessDeniedException("只能看到忙碌時段");
        }
        event.getCalendar().getName(); // load the lazy calendar while the session is open
        return new Access(event, member.getRole(), events.isBookingEvent(eventId));
    }

    /** @throws IllegalArgumentException when the form values do not make a valid event */
    @Transactional
    public Event create(Long userId, EventCommand command) {
        CalendarMember member = editableMember(command.calendarId(), userId);
        Event event = new Event(member.getCalendar(), member.getUser());
        apply(event, command);
        rejectIfInPast(event);
        return events.save(event);
    }

    @Transactional
    public Event update(Long eventId, Long userId, EventCommand command) {
        Event event = events.findById(eventId).orElseThrow(EventService::notFound);
        editableMember(event.getCalendar().getId(), userId);
        rejectIfBookingEvent(eventId);
        if (!event.getCalendar().getId().equals(command.calendarId())) {
            event.setCalendar(editableMember(command.calendarId(), userId).getCalendar());
        }
        apply(event, command);
        return event;
    }

    @Transactional
    public void delete(Long eventId, Long userId) {
        Event event = events.findById(eventId).orElseThrow(EventService::notFound);
        editableMember(event.getCalendar().getId(), userId);
        rejectIfBookingEvent(eventId);
        events.delete(event);
    }

    private void rejectIfBookingEvent(Long eventId) {
        if (events.isBookingEvent(eventId)) {
            throw new AccessDeniedException(BOOKING_EVENT_LOCKED);
        }
    }

    private CalendarMember editableMember(Long calendarId, Long userId) {
        CalendarMember member = members.findByCalendarIdAndUserId(calendarId, userId)
                .orElseThrow(EventService::notFound);
        if (!member.getRole().canEditEvents()) {
            throw new AccessDeniedException("沒有編輯這個行事曆的權限");
        }
        return member;
    }

    private void apply(Event event, EventCommand c) {
        String title = c.title() == null ? "" : c.title().trim();
        if (title.isEmpty()) {
            throw new IllegalArgumentException("請輸入標題");
        }
        if (c.startDate() == null || c.endDate() == null) {
            throw new IllegalArgumentException("請選擇開始與結束日期");
        }

        // 表單上的日期時間是台北當地時間,存進資料庫前換成絕對時間點(Instant)。
        // 全天活動:從第一天當地 00:00 到「最後一天的隔天」00:00,結束是不包含的(半開區間),
        // 所以表單填的結束日期要 +1 天。
        Instant start;
        Instant end;
        if (c.allDay()) {
            if (c.endDate().isBefore(c.startDate())) {
                throw new IllegalArgumentException("結束日期不能早於開始日期");
            }
            start = c.startDate().atStartOfDay(zone).toInstant();
            end = c.endDate().plusDays(1).atStartOfDay(zone).toInstant();
        } else {
            if (c.startTime() == null || c.endTime() == null) {
                throw new IllegalArgumentException("請輸入開始與結束時間");
            }
            start = ZonedDateTime.of(c.startDate(), c.startTime(), zone).toInstant();
            end = ZonedDateTime.of(c.endDate(), c.endTime(), zone).toInstant();
            if (!end.isAfter(start)) {
                throw new IllegalArgumentException("結束時間必須晚於開始時間");
            }
        }

        RecurrenceFreq freq = c.freq() == null ? RecurrenceFreq.NONE : c.freq();
        if (freq != RecurrenceFreq.NONE && (c.interval() < 1 || c.interval() > MAX_INTERVAL)) {
            throw new IllegalArgumentException("重複間隔需在 1 到 " + MAX_INTERVAL + " 之間");
        }
        LocalDate until = freq == RecurrenceFreq.NONE ? null : c.until();
        if (until != null && until.isBefore(c.startDate())) {
            throw new IllegalArgumentException("重複結束日不能早於開始日期");
        }

        event.setTitle(title);
        event.setDescription(blankToNull(c.description()));
        event.setLocation(blankToNull(c.location()));
        event.setAllDay(c.allDay());
        event.setStartAt(start);
        event.setEndAt(end);
        event.setTimeZone(zone.getId());
        event.setRecurrenceFreq(freq);
        event.setRecurrenceInterval(freq == RecurrenceFreq.NONE ? 1 : c.interval());
        event.setRecurrenceUntil(until);
    }

    /** New events may not start in the past; an all-day event may start today. Editing is not restricted. */
    private void rejectIfInPast(Event event) {
        boolean past;
        if (event.isAllDay()) {
            LocalDate today = LocalDate.now(clock.withZone(zone));
            past = event.getStartAt().atZone(zone).toLocalDate().isBefore(today);
        } else {
            past = event.getStartAt().isBefore(clock.instant().truncatedTo(ChronoUnit.MINUTES));
        }
        if (past) {
            throw new IllegalArgumentException("不能在過去的時間新增活動");
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
