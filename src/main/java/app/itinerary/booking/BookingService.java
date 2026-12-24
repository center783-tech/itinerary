package app.itinerary.booking;

import app.itinerary.calendar.Calendar;
import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.CalendarMemberRepository;
import app.itinerary.calendar.Event;
import app.itinerary.calendar.EventCommand;
import app.itinerary.calendar.EventRepository;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.Occurrence;
import app.itinerary.calendar.RecurrenceFreq;
import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BookingService {

    private static final int MAX_NAME = 100;
    private static final int MAX_NOTE = 1000;
    /** 一天最多幾個預約點。 */
    public static final int MAX_POINTS_PER_DAY = 12;
    /** 指定日期模式最多選幾個日期。 */
    public static final int MAX_DATES = 62;
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final SecureRandom RANDOM = new SecureRandom();
    /** 網址代號用的字元,拿掉容易看錯的 0/o、1/l。 */
    private static final String SLUG_CHARS = "abcdefghijkmnpqrstuvwxyz23456789";
    private static final int SLUG_LENGTH = 10;

    private final BookingPageRepository pages;
    private final BookingRepository bookings;
    private final EventService events;
    private final EventRepository eventRows;
    private final CalendarMemberRepository members;
    private final AppUserRepository users;
    private final Clock clock;
    private final ZoneId zone;
    private final ApplicationEventPublisher publisher;
    private final BookingPageEditorRepository editors;
    private final BookingPageHiddenRepository hidden;
    private final BookingPageColorRepository colors;

    public BookingService(BookingPageRepository pages, BookingRepository bookings, EventService events,
                          EventRepository eventRows, CalendarMemberRepository members, AppUserRepository users,
                          Clock clock, ZoneId zone, ApplicationEventPublisher publisher,
                          BookingPageEditorRepository editors, BookingPageHiddenRepository hidden,
                          BookingPageColorRepository colors) {
        this.colors = colors;
        this.hidden = hidden;
        this.publisher = publisher;
        this.editors = editors;
        this.pages = pages;
        this.bookings = bookings;
        this.events = events;
        this.eventRows = eventRows;
        this.members = members;
        this.users = users;
        this.clock = clock;
        this.zone = zone;
    }

    /** 一個可預約的時段。 */
    public record Slot(ZonedDateTime start, ZonedDateTime end) {
    }

    /** 某一天的所有可預約時段,給公開頁面顯示用。 */
    public record DaySlots(LocalDate date, List<Slot> slots) {
        public String label() {
            return "%d 年 %d 月 %d 日(週%s)".formatted(date.getYear(), date.getMonthValue(), date.getDayOfMonth(),
                    "日一二三四五六".charAt(date.getDayOfWeek().getValue() % 7));
        }
    }

    /** 預約頁主人在表單填的設定。 */
    public record PageCommand(Long calendarId, String title, String description,
                              int noticeHours, int daysAhead, boolean enabled, List<BookingWindow> windows,
                              int perUserLimit, ScheduleMode mode, List<BookingDateWindow> dateWindows,
                              String location) {

        /** 沒有地點的版本(地點留空)。 */
        public PageCommand(Long calendarId, String title, String description,
                           int noticeHours, int daysAhead, boolean enabled, List<BookingWindow> windows,
                           int perUserLimit, ScheduleMode mode, List<BookingDateWindow> dateWindows) {
            this(calendarId, title, description, noticeHours, daysAhead, enabled, windows, perUserLimit, mode,
                    dateWindows, null);
        }

        /** 沒特別指定時,每個帳號最多 {@value #DEFAULT_PER_USER_LIMIT} 筆尚未結束的預約。 */
        public static final int DEFAULT_PER_USER_LIMIT = 1;
        /** 每個帳號上限可設定的最大值。 */
        public static final int MAX_PER_USER_LIMIT = 10;

        /** 每週固定模式,指定每個帳號最多幾筆預約。 */
        public PageCommand(Long calendarId, String title, String description,
                           int noticeHours, int daysAhead, boolean enabled, List<BookingWindow> windows,
                           int perUserLimit) {
            this(calendarId, title, description, noticeHours, daysAhead, enabled, windows, perUserLimit,
                    ScheduleMode.WEEKLY, List.of());
        }

        public PageCommand(Long calendarId, String title, String description,
                           int noticeHours, int daysAhead, boolean enabled, List<BookingWindow> windows) {
            this(calendarId, title, description, noticeHours, daysAhead, enabled, windows, DEFAULT_PER_USER_LIMIT);
        }
    }

    /** 這個帳號在這個預約頁的預約已達上限。 */
    public static class BookingLimitReachedException extends RuntimeException {
        public BookingLimitReachedException(int limit) {
            super("你在這個預約頁已經有 " + limit + " 筆預約,達到上限;要改時段請先取消原本的預約");
        }
    }

    /** 挑的時段已經不能預約(被預約走、已過期或超出開放範圍)。 */
    public static class SlotUnavailableException extends RuntimeException {
        public SlotUnavailableException() {
            super("這個時段已經無法預約,請重新選擇");
        }
    }

    // ---------------------------------------------------------------- 主人管理

    // 三種角色:建立者(booking_page.owner_id)、共用編輯者(booking_page_editor)、一般使用者(只能預約)。
    // 建立者與共用編輯者都能修改設定、取消預約、刪除預約頁;只有建立者能管理共用編輯者與更換行事曆。

    /** 自己建立的預約頁,加上被加為共用編輯者(或開放所有帳號編輯)的預約頁。 */
    @Transactional(readOnly = true)
    public List<BookingPage> pagesOf(Long userId) {
        List<BookingPage> result = new ArrayList<>(pages.findByOwner(userId));
        result.addAll(pages.findSharedWith(userId));
        return result;
    }

    /** 「預約的活動」預設的顏色(不屬於任何行事曆,所以用獨立的顏色,和行事曆上的活動區分);每個帳號可以替每個預約頁改色。 */
    public static final String BOOKING_ENTRY_COLOR = "#8b5cf6";

    private static final java.util.regex.Pattern COLOR = java.util.regex.Pattern.compile("#[0-9a-fA-F]{6}");

    /** 這個帳號替各預約頁自選的顏色(預約頁 id → #rrggbb);沒選的不在裡面,用預設色。 */
    @Transactional(readOnly = true)
    public Map<Long, String> pageColors(Long userId) {
        Map<Long, String> result = new java.util.HashMap<>();
        for (BookingPageColor c : colors.findByUserId(userId)) {
            result.put(c.getPageId(), c.getColor());
        }
        return result;
    }

    /** 設定側欄色塊的顏色;空白代表還原預設。和勾選框一樣,只有能管理這個預約頁的人能設。 */
    @Transactional
    public void setPageColor(Long pageId, Long userId, String color) {
        getManageable(pageId, userId);
        Optional<BookingPageColor> row = colors.findByPageIdAndUserId(pageId, userId);
        if (color == null || color.isBlank()) {
            row.ifPresent(colors::delete);
            return;
        }
        if (!COLOR.matcher(color.trim()).matches()) {
            throw new IllegalArgumentException("顏色格式不正確");
        }
        String clean = color.trim().toLowerCase(java.util.Locale.ROOT);
        if (row.isPresent()) {
            row.get().setColor(clean);
        } else {
            colors.save(new BookingPageColor(pageId, userId, clean));
        }
    }

    /**
     * 日曆上「預約的活動」:和行事曆上的預約活動是兩筆不同的東西。
     * <ul>
     *   <li>行事曆上的活動:預約成立時寫進預約頁主人行事曆的活動,唯讀,由左邊「行事曆」的勾選決定顯不顯示。</li>
     *   <li>預約的活動(這裡產生):憑預約紀錄直接畫出來的場次,點下去是 {@code /booked/{代號}},
     *       可以查看與取消預約;由左邊「預約頁」的勾選決定顯不顯示。</li>
     * </ul>
     * 誰會看到:自己當預約者預約的(標題「預約:預約頁名稱」,預約頁名稱本來就對預約者公開,
     * 不洩漏主人行事曆的內容),以及自己能管理的預約頁(建立者、共用編輯者)收到的每一筆
     * (標題「預約:預約者姓名」)。同一筆預約兩種身分都符合時只畫一次,以管理者的標題為準。
     * 取消勾選的預約頁整個不畫。不複製任何資料,預約取消(預約紀錄被刪除)後自然消失。
     */
    @Transactional(readOnly = true)
    public List<Occurrence> bookingOccurrences(Long userId, LocalDate firstDay, LocalDate lastDay) {
        java.time.Instant from = firstDay.atStartOfDay(zone).toInstant();
        java.time.Instant to = lastDay.plusDays(1).atStartOfDay(zone).toInstant();
        java.util.Set<Long> hiddenPages = new java.util.HashSet<>(hidden.pageIdsHiddenBy(userId));
        List<Long> managedIds = pagesOf(userId).stream().map(BookingPage::getId)
                .filter(id -> !hiddenPages.contains(id)).toList();
        java.util.Set<Long> managed = new java.util.HashSet<>(managedIds);

        // 用 id 去重:同一筆預約可能同時是「我預約的」與「我管理的預約頁收到的」。
        Map<Long, Booking> found = new LinkedHashMap<>();
        if (!managedIds.isEmpty()) {
            for (Booking b : bookings.findOverlappingForPages(managedIds, from, to)) {
                found.put(b.getId(), b);
            }
        }
        for (Booking b : bookings.findByBookerOverlapping(userId, from, to)) {
            if (!hiddenPages.contains(b.getPage().getId())) {
                found.putIfAbsent(b.getId(), b);
            }
        }

        Map<Long, String> custom = pageColors(userId);
        List<Occurrence> result = new ArrayList<>();
        for (Booking b : found.values()) {
            // 日曆上只留名字:預約頁主人看預約者姓名,預約者看預約頁名稱(不再有開頭的「預約:」)。
            String title = managed.contains(b.getPage().getId())
                    ? b.getBookerName() : b.getPage().getTitle();
            result.add(new Occurrence(
                    b.getEventId(), null, "預約", title, null,
                    custom.getOrDefault(b.getPage().getId(), BOOKING_ENTRY_COLOR),
                    false, b.getStartAt().atZone(zone), b.getEndAt().atZone(zone), false, false, false,
                    "/booked/" + b.getCancelToken()));
        }
        return result;
    }

    // ---------------------------------------------------------------- 首頁側欄:預約活動顯示與否

    /** 這個帳號在首頁側欄取消勾選的預約頁 id。 */
    @Transactional(readOnly = true)
    public java.util.Set<Long> hiddenPageIds(Long userId) {
        return new java.util.HashSet<>(hidden.pageIdsHiddenBy(userId));
    }

    /** 切換側欄的勾選。只有能管理這個預約頁的人(建立者、共用編輯者)看得到這個選項,其他人一律當作不存在。 */
    @Transactional
    public void setShownOnCalendar(Long pageId, Long userId, boolean shown) {
        getManageable(pageId, userId);
        Optional<BookingPageHidden> row = hidden.findByPageIdAndUserId(pageId, userId);
        if (shown) {
            row.ifPresent(hidden::delete);
        } else if (row.isEmpty()) {
            hidden.save(new BookingPageHidden(pageId, userId));
        }
    }

    /** 只有建立者能拿到;別人(包含共用編輯者)一律當作不存在。用在管理共用編輯者。 */
    @Transactional(readOnly = true)
    public BookingPage getOwned(Long pageId, Long userId) {
        return pages.findWithOwner(pageId)
                .filter(p -> p.getOwner().getId().equals(userId))
                .orElseThrow(BookingService::notFound);
    }

    /** 建立者或共用編輯者能管理的預約頁;一般使用者一律當作不存在。 */
    @Transactional(readOnly = true)
    public BookingPage getManageable(Long pageId, Long userId) {
        return pages.findWithOwner(pageId)
                .filter(p -> canManage(p, userId))
                .orElseThrow(BookingService::notFound);
    }

    /** 這個人是不是建立者或共用編輯者。 */
    @Transactional(readOnly = true)
    public boolean canManage(BookingPage page, Long userId) {
        return page.getOwner().getId().equals(userId) || page.isAllUsersEdit()
                || editors.isEditor(page.getId(), userId);
    }

    @Transactional(readOnly = true)
    public List<AppUser> editorsOf(Long pageId, Long userId) {
        getManageable(pageId, userId);
        return editors.findByPageWithUser(pageId).stream().map(BookingPageEditor::getUser).toList();
    }

    /** 建立者用 Email 加入共用編輯者。對方必須已經有帳號(帳號由管理者建立)。 */
    @Transactional
    public AppUser addEditor(Long pageId, Long ownerId, String email) {
        BookingPage page = getOwned(pageId, ownerId);
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(normalized).matches()) {
            throw new IllegalArgumentException("請輸入正確的 Email");
        }
        AppUser user = users.findByEmailIgnoreCase(normalized)
                .orElseThrow(() -> new IllegalArgumentException("找不到這個 Email 的帳號,請先請管理者建立帳號"));
        if (user.getId().equals(ownerId)) {
            throw new IllegalArgumentException("你是建立者,不需要加入自己");
        }
        if (editors.isEditor(pageId, user.getId())) {
            throw new IllegalArgumentException("這個帳號已經是共用編輯者");
        }
        editors.save(new BookingPageEditor(page, user));
        return user;
    }

    /**
     * 建立者切換「所有帳號都是共用編輯者」。打開時是動態的:之後才新增的帳號也自動算在內,
     * 不會一筆筆寫進 booking_page_editor;關掉後只剩個別加入的共用編輯者。
     */
    @Transactional
    public void setAllUsersEdit(Long pageId, Long ownerId, boolean allUsersEdit) {
        getOwned(pageId, ownerId).setAllUsersEdit(allUsersEdit);
    }

    /** 建立者移除共用編輯者。 */
    @Transactional
    public void removeEditor(Long pageId, Long ownerId, Long editorUserId) {
        getOwned(pageId, ownerId);
        editors.delete(editors.find(pageId, editorUserId).orElseThrow(BookingService::notFound));
    }

    /** 共用編輯者自己退出。 */
    @Transactional
    public void leaveEditors(Long pageId, Long userId) {
        editors.delete(editors.find(pageId, userId).orElseThrow(BookingService::notFound));
    }

    @Transactional
    public BookingPage createPage(Long userId, PageCommand command) {
        AppUser owner = users.findById(userId).orElseThrow(BookingService::notFound);
        if (!owner.getRole().canCreateBookingPages()) {
            throw new AccessDeniedException("只有建立者或管理員可以建立預約頁");
        }
        BookingPage page = new BookingPage(owner, editableCalendar(command.calendarId(), userId), newSlug());
        apply(page, command);
        return pages.save(page);
    }

    @Transactional
    public BookingPage updatePage(Long pageId, Long userId, PageCommand command) {
        BookingPage page = getManageable(pageId, userId);
        // 預約會用建立者的身分建立活動,所以只有建立者能換行事曆;共用編輯者沿用原本的。
        if (command.calendarId() != null && !page.getCalendar().getId().equals(command.calendarId())) {
            if (!page.getOwner().getId().equals(userId)) {
                throw new IllegalArgumentException("只有建立者可以更換預約寫入的行事曆");
            }
            page.setCalendar(editableCalendar(command.calendarId(), userId));
        }
        String oldLocation = page.getLocation();
        apply(page, command);
        // 地點改了:還沒發生的預約,行事曆上的活動地點一起更新(已經發生的不動)。
        if (!java.util.Objects.equals(oldLocation, page.getLocation())) {
            for (Booking booking : bookings.findUpcoming(pageId, clock.instant())) {
                eventRows.findById(booking.getEventId()).ifPresent(e -> e.setLocation(page.getLocation()));
            }
        }
        return page;
    }

    /**
     * 刪除預約頁。還沒發生的預約要連同行事曆上的活動一起刪,免得留下沒人處理的空殼;
     * 已經發生的預約只是歷史紀錄,活動留著,預約資料由資料庫的 ON DELETE CASCADE 清掉。
     */
    @Transactional
    public void deletePage(Long pageId, Long userId) {
        BookingPage page = getManageable(pageId, userId);
        for (Booking booking : bookings.findUpcoming(pageId, clock.instant())) {
            removeBooking(booking);
        }
        // 資料庫也會 ON DELETE CASCADE,但先用 Hibernate 刪,避免同一個交易裡還留著指向已刪預約頁的物件。
        editors.deleteAll(editors.findByPageWithUser(pageId));
        pages.delete(page);
    }

    @Transactional(readOnly = true)
    public List<Booking> upcomingBookings(Long pageId, Long userId) {
        getManageable(pageId, userId);
        return bookings.findUpcoming(pageId, clock.instant());
    }

    @Transactional
    public void cancelByOwner(Long bookingId, Long userId) {
        Booking booking = bookings.findWithPage(bookingId)
                .filter(b -> canManage(b.getPage(), userId))
                .orElseThrow(BookingService::notFound);
        removeBooking(booking);
    }

    // ---------------------------------------------------------------- 公開預約

    /** 停用的預約頁對外就像不存在。 */
    @Transactional(readOnly = true)
    public BookingPage findPublic(String slug) {
        return pages.findBySlugWithOwner(slug)
                .filter(BookingPage::isEnabled)
                .orElseThrow(BookingService::notFound);
    }

    /**
     * 從 {@code from} 起連續 {@code days} 天裡,有可預約時段的日子。
     * {@code count} 是預約者需要的連續時段數,只列出後面連續 count 格都空著的開始時間。
     */
    @Transactional(readOnly = true)
    public List<DaySlots> daysWithSlots(BookingPage page, LocalDate from, int days, int count) {
        Map<LocalDate, List<Slot>> byDay = new LinkedHashMap<>();
        for (Slot slot : slots(page, from, from.plusDays(days - 1L), count)) {
            byDay.computeIfAbsent(slot.start().toLocalDate(), d -> new ArrayList<>()).add(slot);
        }
        return byDay.entrySet().stream().map(e -> new DaySlots(e.getKey(), e.getValue())).toList();
    }

    /** 單一時段(一格)的可預約清單。 */
    @Transactional(readOnly = true)
    public List<Slot> slots(BookingPage page, LocalDate first, LocalDate last) {
        return slots(page, first, last, 1);
    }

    /**
     * 預約者要連續 {@code count} 個預約點時,所有還能預約的「整段」。
     * <p>「連續」是指一個接著一個:上一個的結束時間正好等於下一個的開始時間。
     * 預約點依開始時間排序後,同一天的預約點不會互相重疊,所以只要看排序後相鄰的兩個是否銜接,
     * 往後連續檢查 count - 1 次都銜接,就是一整段;傳回的 Slot 從第一個的開頭到最後一個的結尾。
     */
    @Transactional(readOnly = true)
    public List<Slot> slots(BookingPage page, LocalDate first, LocalDate last, int count) {
        List<Slot> singles = singleSlots(page, first, last);
        if (count <= 1) {
            return singles;
        }
        List<Slot> ranges = new ArrayList<>();
        for (int i = 0; i + count <= singles.size(); i++) {
            boolean adjacent = true;
            for (int k = i; k < i + count - 1 && adjacent; k++) {
                adjacent = singles.get(k).end().toInstant().equals(singles.get(k + 1).start().toInstant());
            }
            if (adjacent) {
                ranges.add(new Slot(singles.get(i).start(), singles.get(i + count - 1).end()));
            }
        }
        return ranges;
    }

    /**
     * 算出 first..last(含)之間所有還能預約的單一預約點。
     * <p>每週設定的每一段「開始–結束」就是一個預約點,再扣掉:
     * 提前通知時間內的、超出開放天數的、主人行事曆上已經有活動的、這個頁面已被預約的。
     */
    private List<Slot> singleSlots(BookingPage page, LocalDate first, LocalDate last) {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        // 只開放「今天」到「今天 + daysAhead」;要求的範圍超出時就截短。
        LocalDate from = first.isBefore(today) ? today : first;
        LocalDate to = last.isAfter(today.plusDays(page.getDaysAhead())) ? today.plusDays(page.getDaysAhead()) : last;
        if (from.isAfter(to)) {
            return List.of();
        }
        Instant now = clock.instant();
        Instant earliest = now.plus(Duration.ofHours(page.getNoticeHours()));

        // 主人所有看得到的行事曆上「有時間」的活動都算忙碌(含只能看忙碌時段的行事曆)。
        // 全天活動不擋預約:它常是提醒或假日標記,擋掉整天通常不是主人要的。
        List<Occurrence> busy = events.occurrences(page.getOwner().getId(), from, to).stream()
                .filter(o -> !o.allDay())
                .toList();
        List<Booking> taken = bookings.findOverlapping(page.getId(),
                from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant());

        List<Slot> result = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            for (TimeRange window : pointsOn(page, day)) {
                ZonedDateTime start = day.atTime(window.start()).atZone(zone);
                ZonedDateTime end = day.atTime(window.end()).atZone(zone);
                // 開始時間已到或已過的不開放(提前通知設 0 也一樣),還要符合提前通知時間。
                if (!start.toInstant().isAfter(now) || start.toInstant().isBefore(earliest)) {
                    continue;
                }
                boolean clashesWithEvent = busy.stream().anyMatch(o -> overlaps(
                        o.start().toInstant(), o.end().toInstant(), start.toInstant(), end.toInstant()));
                boolean clashesWithBooking = taken.stream().anyMatch(b -> overlaps(
                        b.getStartAt(), b.getEndAt(), start.toInstant(), end.toInstant()));
                if (!clashesWithEvent && !clashesWithBooking) {
                    result.add(new Slot(start, end));
                }
            }
        }
        result.sort(Comparator.comparing(Slot::start));
        return result;
    }

    /** 一個預約點當天的開始與結束時間。 */
    private record TimeRange(LocalTime start, LocalTime end) {
    }

    /**
     * 某一天有哪些預約點,看預約頁選的開放方式:
     * 每週固定 → 這個星期幾設定的預約點;指定日期 → 主人挑的那個日期上的預約點。
     * 另一種模式的設定仍保留在資料庫,但不會產生任何時段。
     */
    private static List<TimeRange> pointsOn(BookingPage page, LocalDate day) {
        List<TimeRange> points = new ArrayList<>();
        if (page.getMode() == ScheduleMode.DATES) {
            for (BookingDateWindow w : page.getDateWindows()) {
                if (w.date().equals(day)) {
                    points.add(new TimeRange(w.startTime(), w.endTime()));
                }
            }
        } else {
            for (BookingWindow w : page.getWindows()) {
                if (w.dayOfWeek() == day.getDayOfWeek().getValue()) {
                    points.add(new TimeRange(w.startTime(), w.endTime()));
                }
            }
        }
        return points;
    }

    /** 從這個開始時間起連續 {@code count} 個預約點,現在是不是都合法且仍可預約。 */
    @Transactional(readOnly = true)
    public Optional<Slot> findSlot(BookingPage page, LocalDateTime start, int count) {
        ZonedDateTime wanted = start.atZone(zone);
        LocalDate day = wanted.toLocalDate();
        return slots(page, day, day, count).stream().filter(s -> s.start().equals(wanted)).findFirst();
    }

    public Optional<Slot> findSlot(BookingPage page, LocalDateTime start) {
        return findSlot(page, start, 1);
    }

    /**
     * 預約一個時段並在主人的行事曆上建立活動。
     *
     * @throws SlotUnavailableException 時段已不可預約
     * @throws IllegalArgumentException 姓名、Email 或備註不合規格
     */
    @Transactional
    public Booking book(String slug, LocalDateTime start, String name, String email, String note) {
        return book(slug, start, 1, name, email, note);
    }

    /**
     * 已登入的使用者預約一個時段。姓名與 Email 取自帳號;同一個預約頁裡,
     * 這個帳號尚未結束的預約數不能超過預約頁設定的上限。
     *
     * @throws BookingLimitReachedException 已達每個帳號的上限
     * @throws SlotUnavailableException 時段已不可預約
     */
    @Transactional
    public Booking bookForUser(String slug, LocalDateTime start, Long userId, String note) {
        // 先鎖預約頁(原因見下方 book 的註解),同一個人同時送兩次也會排隊,上限不會被繞過。
        BookingPage page = lockEnabledPage(slug);
        AppUser user = users.findById(userId).orElseThrow(BookingService::notFound);
        int limit = page.getPerUserLimit();
        if (bookings.findUpcomingByBooker(page.getId(), userId, clock.instant()).size() >= limit) {
            throw new BookingLimitReachedException(limit);
        }
        return bookLocked(page, start, 1, user.getDisplayName(), user.getEmail(), note, userId);
    }

    /** 這個帳號在這個預約頁還沒結束的預約,給預約頁顯示「你的預約」。 */
    @Transactional(readOnly = true)
    public List<Booking> myUpcoming(BookingPage page, Long userId) {
        return bookings.findUpcomingByBooker(page.getId(), userId, clock.instant());
    }

    /**
     * 不經帳號直接預約(不檢查每個帳號的上限)。網站畫面一律走 {@link #bookForUser};
     * 這個方法留給測試與內部使用。可以連續預約 {@code count} 個時段,整段變成一筆活動。
     */
    @Transactional
    public Booking book(String slug, LocalDateTime start, int count, String name, String email, String note) {
        return bookLocked(lockEnabledPage(slug), start, count, name, email, note, null);
    }

    private BookingPage lockEnabledPage(String slug) {
        // 第一件事就是鎖住預約頁。順序很重要:MySQL 在交易內第一次「不加鎖的讀取」就會固定快照,
        // 如果先讀了預約資料才排隊等鎖,就會看到過期的畫面,以為時段還空著。
        return pages.findBySlugForUpdate(slug)
                .filter(BookingPage::isEnabled)
                .orElseThrow(BookingService::notFound);
    }

    private Booking bookLocked(BookingPage page, LocalDateTime start, int count,
                               String name, String email, String note, Long bookerUserId) {
        if (count < 1 || count > 10) {
            throw new IllegalArgumentException("一次最多預約 10 個時段");
        }
        String cleanName = name == null ? "" : name.trim();
        String cleanEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        String cleanNote = note == null || note.isBlank() ? null : note.trim();
        if (cleanName.isEmpty() || cleanName.length() > MAX_NAME) {
            throw new IllegalArgumentException("請輸入姓名(最多 " + MAX_NAME + " 字)");
        }
        if (cleanEmail.length() > 255 || !EMAIL.matcher(cleanEmail).matches()) {
            throw new IllegalArgumentException("Email 格式不正確");
        }
        if (cleanNote != null && cleanNote.length() > MAX_NOTE) {
            throw new IllegalArgumentException("備註最多 " + MAX_NOTE + " 字");
        }

        // 不信任瀏覽器送來的時間:重新算一次可預約時段,開始時間必須真的在名單裡。
        Slot slot = findSlot(page, start, count).orElseThrow(SlotUnavailableException::new);

        String description = describe(cleanName, cleanEmail, count, cleanNote);
        Event event;
        try {
            event = events.create(page.getOwner().getId(), new EventCommand(
                    page.getCalendar().getId(), "預約:" + cleanName, description, page.getLocation(), false,
                    slot.start().toLocalDate(), slot.start().toLocalTime(),
                    slot.end().toLocalDate(), slot.end().toLocalTime(),
                    RecurrenceFreq.NONE, 1, null));
        } catch (AccessDeniedException | ResponseStatusException e) {
            // 主人已經不能編輯目標行事曆(被移除或降權),這個預約頁暫時不能用。
            throw new IllegalArgumentException("這個預約頁目前無法使用");
        }

        // saveAndFlush 讓唯一鍵 (page_id, start_at) 立刻檢查:同一時間兩個人一起預約時,
        // 後到的會丟出 DataIntegrityViolationException,交易回復,活動也不會留下。
        Booking booking = new Booking(page, event.getId(), slot.start().toInstant(),
                slot.end().toInstant(), cleanName, cleanEmail, cleanNote, newToken(), count);
        booking.setBookerUserId(bookerUserId);
        Booking saved = bookings.saveAndFlush(booking);
        // 通知主人。事件只在交易成功提交後才會被處理(見 BookingPushNotifier),預約失敗回復就不會誤發。
        publisher.publishEvent(BookingChanged.of(BookingChanged.Kind.CREATED, saved));
        return saved;
    }

    /** 行事曆上預約活動的說明欄文字;預約成立與修改備註時都用它,兩邊才會一致。 */
    private static String describe(String name, String email, int count, String note) {
        return "預約者:" + name + "\nEmail:" + email
                + (count > 1 ? "\n預約點數:" + count : "")
                + (note == null ? "" : "\n備註:" + note);
    }

    /**
     * 修改預約的說明(備註)。權限由呼叫端檢查(預約者本人、預約頁建立者或共用編輯者)。
     * 同步更新行事曆上預約活動的說明欄,不然兩邊的內容會不一樣。
     *
     * @throws IllegalArgumentException 太長
     */
    @Transactional
    public Booking updateNote(String token, String note) {
        Booking booking = findByToken(token);
        String clean = note == null || note.isBlank() ? null : note.trim();
        if (clean != null && clean.length() > MAX_NOTE) {
            throw new IllegalArgumentException("說明最多 " + MAX_NOTE + " 字");
        }
        booking.setNote(clean);
        eventRows.findById(booking.getEventId()).ifPresent(e -> e.setDescription(
                describe(booking.getBookerName(), booking.getBookerEmail(), booking.getSlotCount(), clean)));
        return booking;
    }

    @Transactional(readOnly = true)
    public Booking findByToken(String token) {
        return bookings.findByToken(token).orElseThrow(BookingService::notFound);
    }

    /** 預約者用連結取消;已經開始的預約不能取消。 */
    @Transactional
    public void cancel(String token) {
        Booking booking = findByToken(token);
        if (!booking.getStartAt().isAfter(clock.instant())) {
            throw new IllegalArgumentException("已經開始的預約不能取消");
        }
        removeBooking(booking);
        publisher.publishEvent(BookingChanged.of(BookingChanged.Kind.CANCELLED_BY_BOOKER, booking));
    }

    // ---------------------------------------------------------------- 內部

    /**
     * 刪除預約與它在行事曆上的活動。順序不能反:先刪預約再刪活動,
     * 否則資料庫會因為 ON DELETE CASCADE 先把預約刪掉,Hibernate 隨後再刪就找不到那一列而失敗。
     */
    private void removeBooking(Booking booking) {
        bookings.delete(booking);
        eventRows.deleteById(booking.getEventId());
    }

    private void apply(BookingPage page, PageCommand c) {
        String title = c.title() == null ? "" : c.title().trim();
        if (title.isEmpty() || title.length() > 100) {
            throw new IllegalArgumentException("標題需為 1 到 100 個字");
        }
        if (c.description() != null && c.description().length() > 2000) {
            throw new IllegalArgumentException("說明最多 2000 字");
        }
        if (c.noticeHours() < 0 || c.noticeHours() > 720) {
            throw new IllegalArgumentException("提前通知時間需在 0 到 720 小時之間");
        }
        if (c.daysAhead() < 1 || c.daysAhead() > 365) {
            throw new IllegalArgumentException("開放天數需在 1 到 365 天之間");
        }
        if (c.perUserLimit() < 1 || c.perUserLimit() > PageCommand.MAX_PER_USER_LIMIT) {
            throw new IllegalArgumentException("每個帳號最多預約數需在 1 到 " + PageCommand.MAX_PER_USER_LIMIT + " 之間");
        }
        ScheduleMode mode = c.mode() == null ? ScheduleMode.WEEKLY : c.mode();
        List<BookingWindow> weekly = c.windows() == null ? List.of() : c.windows();
        List<BookingDateWindow> dated = c.dateWindows() == null ? List.of() : c.dateWindows();
        // 被選到的模式一定要有預約點;沒被選到的模式有填就一併檢查並保留,以後切回去還在。
        validateWindows(weekly, mode == ScheduleMode.WEEKLY);
        validateDateWindows(dated, mode == ScheduleMode.DATES);

        String location = c.location() == null ? "" : c.location().trim();
        if (location.length() > 200) {
            throw new IllegalArgumentException("地點最多 200 字");
        }
        page.setLocation(location.isEmpty() ? null : location);
        page.setTitle(title);
        page.setDescription(c.description() == null || c.description().isBlank() ? null : c.description().trim());
        page.setNoticeHours(c.noticeHours());
        page.setDaysAhead(c.daysAhead());
        page.setPerUserLimit(c.perUserLimit());
        page.setEnabled(c.enabled());
        page.setMode(mode);
        // 先複製再清空:傳進來的清單可能就是 page 自己的集合,直接清空會把來源一起清掉。
        List<BookingWindow> weeklyCopy = List.copyOf(weekly);
        page.getWindows().clear();
        page.getWindows().addAll(weeklyCopy);
        List<BookingDateWindow> datedCopy = List.copyOf(dated);
        page.getDateWindows().clear();
        page.getDateWindows().addAll(datedCopy);
    }

    /**
     * 每個「開始–結束」都是一個預約點,所以同一天的預約點不能互相重疊:
     * 重疊的話同一段時間會被當成兩個點,兩個人可以同時預約到同一段時間。
     * 做法是把每天的預約點依開始時間排序,後一個的開始不能早於前一個的結束。
     */
    private static void validateWindows(List<BookingWindow> windows, boolean required) {
        if (windows.isEmpty()) {
            if (required) {
                throw new IllegalArgumentException("請至少開放一個預約點");
            }
            return;
        }
        Map<Integer, List<BookingWindow>> byDay = new TreeMap<>();
        for (BookingWindow w : windows) {
            if (w.dayOfWeek() < 1 || w.dayOfWeek() > 7) {
                throw new IllegalArgumentException("可預約的星期不正確");
            }
            if (w.startTime() == null || w.endTime() == null || !w.endTime().isAfter(w.startTime())) {
                throw new IllegalArgumentException("每個預約點的結束時間必須晚於開始時間");
            }
            byDay.computeIfAbsent(w.dayOfWeek(), d -> new ArrayList<>()).add(w);
        }
        for (List<BookingWindow> day : byDay.values()) {
            if (day.size() > MAX_POINTS_PER_DAY) {
                throw new IllegalArgumentException("一天最多 " + MAX_POINTS_PER_DAY + " 個預約點");
            }
            day.sort(Comparator.comparing(BookingWindow::startTime));
            for (int i = 1; i < day.size(); i++) {
                if (day.get(i).startTime().isBefore(day.get(i - 1).endTime())) {
                    throw new IllegalArgumentException("同一天的預約點時間不能重疊");
                }
            }
        }
    }

    /** 指定日期模式的檢查,規則和每週模式一樣,只是「哪一天」是實際日期;日期數量也有上限。 */
    private static void validateDateWindows(List<BookingDateWindow> windows, boolean required) {
        if (windows.isEmpty()) {
            if (required) {
                throw new IllegalArgumentException("請至少選一個日期並開放一個預約點");
            }
            return;
        }
        Map<LocalDate, List<BookingDateWindow>> byDate = new TreeMap<>();
        for (BookingDateWindow w : windows) {
            if (w.date() == null) {
                throw new IllegalArgumentException("請選擇日期");
            }
            if (w.startTime() == null || w.endTime() == null || !w.endTime().isAfter(w.startTime())) {
                throw new IllegalArgumentException("每個預約點的結束時間必須晚於開始時間");
            }
            byDate.computeIfAbsent(w.date(), d -> new ArrayList<>()).add(w);
        }
        if (byDate.size() > MAX_DATES) {
            throw new IllegalArgumentException("最多選 " + MAX_DATES + " 個日期");
        }
        for (List<BookingDateWindow> day : byDate.values()) {
            if (day.size() > MAX_POINTS_PER_DAY) {
                throw new IllegalArgumentException("一天最多 " + MAX_POINTS_PER_DAY + " 個預約點");
            }
            day.sort(Comparator.comparing(BookingDateWindow::startTime));
            for (int i = 1; i < day.size(); i++) {
                if (day.get(i).startTime().isBefore(day.get(i - 1).endTime())) {
                    throw new IllegalArgumentException("同一天的預約點時間不能重疊");
                }
            }
        }
    }

    private CalendarMember editableMember(Long calendarId, Long userId) {
        CalendarMember member = members.findByCalendarIdAndUserId(calendarId, userId)
                .orElseThrow(BookingService::notFound);
        if (!member.getRole().canEditEvents()) {
            throw new AccessDeniedException("沒有這個行事曆的編輯權限");
        }
        return member;
    }

    private Calendar editableCalendar(Long calendarId, Long userId) {
        return editableMember(calendarId, userId).getCalendar();
    }

    private String newSlug() {
        String slug;
        do {
            StringBuilder sb = new StringBuilder(SLUG_LENGTH);
            for (int i = 0; i < SLUG_LENGTH; i++) {
                sb.append(SLUG_CHARS.charAt(RANDOM.nextInt(SLUG_CHARS.length())));
            }
            slug = sb.toString();
        } while (pages.existsBySlug(slug));
        return slug;
    }

    /** 24 個隨機位元組轉成 32 個網址安全字元,猜不到。 */
    private static String newToken() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static boolean overlaps(Instant aStart, Instant aEnd, Instant bStart, Instant bEnd) {
        return aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
