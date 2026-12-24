package app.itinerary.web;

import app.itinerary.booking.BookingDateWindow;
import app.itinerary.booking.BookingPage;
import app.itinerary.booking.BookingService;
import app.itinerary.booking.BookingWindow;
import app.itinerary.booking.ScheduleMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * 預約頁設定表單。每個星期一區(共 7 區):勾選才開放,「數量」下拉選單決定那天有幾個預約點,
 * 每個預約點各自填「開始」與「結束」時間,可以自由設定、長度也可以不同。
 * 例如週一數量 2:09:00–10:00 與 10:00–11:30 就是兩個預約點。
 * <p>開放方式二選一({@link ScheduleMode}):每週固定(用上面的 7 個星期),
 * 或指定日期(一個個挑實際日期,每個日期各自設定預約點,放在 {@code dateDays})。兩邊的設定都保留。
 */
public class BookingPageForm {

    public static final int MAX_POINTS_PER_DAY = BookingService.MAX_POINTS_PER_DAY;

    /** 一個預約點的開始與結束時間。 */
    public static class Range {
        @DateTimeFormat(iso = DateTimeFormat.ISO.TIME)
        private LocalTime start;

        @DateTimeFormat(iso = DateTimeFormat.ISO.TIME)
        private LocalTime end;

        public Range() {
        }

        Range(LocalTime start, LocalTime end) {
            this.start = start;
            this.end = end;
        }

        public LocalTime getStart() { return start; }
        public void setStart(LocalTime start) { this.start = start; }
        public LocalTime getEnd() { return end; }
        public void setEnd(LocalTime end) { this.end = end; }
    }

    /** 一個星期(每週模式)或一個日期(指定日期模式)的設定。 */
    public static class DayRow {
        /** 指定日期模式才用;每週模式的星期由位置決定,這裡是 null。 */
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate date;

        private boolean enabled;

        /** 這天有幾個預約點;沒勾選的星期一律是 0(畫面上鎖定),勾選後從 1 起。 */
        private int count;

        /**
         * 固定備好 {@link #MAX_POINTS_PER_DAY} 列讓畫面逐列顯示;真正使用的只有前 {@code count} 列,
         * 其餘的忽略(畫面上用 JavaScript 隱藏)。
         */
        private List<Range> ranges = new ArrayList<>();

        public LocalDate getDate() { return date; }
        public void setDate(LocalDate date) { this.date = date; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getCount() { return count; }
        public void setCount(int count) { this.count = count; }
        public List<Range> getRanges() { return ranges; }
        public void setRanges(List<Range> ranges) { this.ranges = ranges; }
    }

    private static final String[] DAY_NAMES = {"週一", "週二", "週三", "週四", "週五", "週六", "週日"};

    private Long calendarId;
    private String title;
    private String description;
    private String location;
    private int noticeHours = 12;
    private int daysAhead = 30;
    private int perUserLimit = BookingService.PageCommand.DEFAULT_PER_USER_LIMIT;
    private boolean enabled = true;
    private ScheduleMode mode = ScheduleMode.WEEKLY;
    private List<DayRow> days = new ArrayList<>();
    private List<DayRow> dateDays = new ArrayList<>();

    /** 新增時的預設值:週一到週五各三個預約點 09:00–10:00、10:00–11:00、11:00–12:00。 */
    public static BookingPageForm defaults(Long calendarId) {
        BookingPageForm form = new BookingPageForm();
        form.calendarId = calendarId;
        form.normalize();
        for (int day = 0; day < 5; day++) {
            DayRow row = form.days.get(day);
            row.enabled = true;
            row.count = 3;
            for (int i = 0; i < 3; i++) {
                row.ranges.set(i, new Range(LocalTime.of(9 + i, 0), LocalTime.of(10 + i, 0)));
            }
        }
        return form;
    }

    /** {@code today} 用來略過已經過去的指定日期:它們不會再產生時段,存檔時就自然清掉。 */
    public static BookingPageForm from(BookingPage page, LocalDate today) {
        BookingPageForm form = new BookingPageForm();
        form.calendarId = page.getCalendar().getId();
        form.title = page.getTitle();
        form.description = page.getDescription();
        form.location = page.getLocation();
        form.noticeHours = page.getNoticeHours();
        form.daysAhead = page.getDaysAhead();
        form.perUserLimit = page.getPerUserLimit();
        form.enabled = page.isEnabled();
        form.mode = page.getMode();
        form.normalize();
        // 把資料庫裡每個預約點依星期分組、依開始時間排好,填回對應星期的前幾列。
        List<BookingWindow> sorted = page.getWindows().stream()
                .sorted(Comparator.comparingInt(BookingWindow::dayOfWeek).thenComparing(BookingWindow::startTime))
                .toList();
        for (BookingWindow w : sorted) {
            DayRow row = form.days.get(w.dayOfWeek() - 1);
            if (row.count < MAX_POINTS_PER_DAY) {
                row.ranges.set(row.count, new Range(w.startTime(), w.endTime()));
                row.count++;
                row.enabled = true;
            }
        }
        // 指定日期:依日期分組(日期小的在前),每個日期一區。
        Map<LocalDate, List<BookingDateWindow>> byDate = new LinkedHashMap<>();
        page.getDateWindows().stream()
                .filter(w -> !w.date().isBefore(today))
                .sorted(Comparator.comparing(BookingDateWindow::date).thenComparing(BookingDateWindow::startTime))
                .forEach(w -> byDate.computeIfAbsent(w.date(), d -> new ArrayList<>()).add(w));
        for (Map.Entry<LocalDate, List<BookingDateWindow>> entry : byDate.entrySet()) {
            DayRow row = new DayRow();
            row.date = entry.getKey();
            row.enabled = true;
            padRanges(row);
            for (BookingDateWindow w : entry.getValue()) {
                if (row.count < MAX_POINTS_PER_DAY) {
                    row.ranges.set(row.count++, new Range(w.startTime(), w.endTime()));
                }
            }
            form.dateDays.add(row);
        }
        return form;
    }

    /** 收起時最多列出幾個日期,更多的要按「查看更多」才展開。 */
    public static final int MAX_LISTED_DATES = 8;

    /**
     * 一個星期在開放範圍內的預計日期。{@code summary} 是收起時顯示的(最多 {@value #MAX_LISTED_DATES} 個),
     * {@code full} 是全部;日期超過上限時畫面會多一個「查看更多/收起」按鈕。
     */
    public record WeekdayDates(String summary, String full, int count) {
        public boolean isMore() {
            return count > MAX_LISTED_DATES;
        }
    }

    /**
     * 每個星期(週一到週日)在「最多開放幾天」的範圍內會出現的所有日期,例如設 14 天、今天是 12/19(週六)時,
     * 週一是 12/21 和 12/28。範圍是今天到「今天 + 天數」(含頭尾),和預約者實際看得到的時段範圍一致。
     * 傳回 7 筆,依序是週一到週日。
     */
    public static List<WeekdayDates> weekdayDates(LocalDate today, int daysAhead) {
        return weekdayDates(today, null, daysAhead, List.of());
    }

    /**
     * 同上,但「今天」只有在今天那個星期還有開始時間未過的預約點時才列出:
     * 例如現在 10:30、週四只設 09:00–10:00,今天(週四)就不列,下週四照列。
     * 這個星期沒勾選或沒填時間時,今天照舊列出(只是日曆參考)。{@code now} 是台北時間的現在時刻。
     */
    public static List<WeekdayDates> weekdayDates(LocalDate today, LocalTime now, int daysAhead, List<DayRow> weekly) {
        int days = Math.max(0, Math.min(daysAhead, 366));
        int todayDow = today.getDayOfWeek().getValue();
        boolean todayPassed = now != null && weekly.size() >= todayDow
                && allStartsPassed(weekly.get(todayDow - 1), now);
        List<WeekdayDates> result = new ArrayList<>();
        for (int dow = 1; dow <= 7; dow++) {
            List<String> dates = new ArrayList<>();
            LocalDate first = dow == todayDow && todayPassed ? today.plusDays(1) : today;
            for (LocalDate d = first; !d.isAfter(today.plusDays(days)); d = d.plusDays(1)) {
                if (d.getDayOfWeek().getValue() == dow) {
                    dates.add(d.getMonthValue() + "/" + d.getDayOfMonth());
                }
            }
            if (dates.isEmpty()) {
                result.add(new WeekdayDates("這段期間沒有", "這段期間沒有", 0));
                continue;
            }
            // 日期之間用逗號隔開,例如「日期 12/21, 12/28」。
            String full = "日期 " + String.join(", ", dates);
            String summary = dates.size() > MAX_LISTED_DATES
                    ? "日期 " + String.join(", ", dates.subList(0, MAX_LISTED_DATES)) + " …"
                    : full;
            result.add(new WeekdayDates(summary, full, dates.size()));
        }
        return result;
    }

    /** 這個星期有設定預約點,而且每個預約點的開始時間都不晚於 {@code now}(都已經過了)。 */
    private static boolean allStartsPassed(DayRow row, LocalTime now) {
        if (row == null || !row.isEnabled() || row.getCount() <= 0) {
            return false;
        }
        List<LocalTime> starts = row.getRanges().stream().limit(row.getCount())
                .map(Range::getStart).filter(java.util.Objects::nonNull).toList();
        return !starts.isEmpty() && starts.stream().noneMatch(t -> t.isAfter(now));
    }

    /**
     * 補齊畫面需要的結構:7 個星期、每個星期固定 {@link #MAX_POINTS_PER_DAY} 列。
     * 表單送回來時 Spring 只會建出有送欄位的列;驗證失敗要重新顯示時,缺的列要補上才不會出錯。
     */
    public void normalize() {
        while (days.size() < 7) {
            days.add(new DayRow());
        }
        days.forEach(BookingPageForm::padRanges);
        dateDays.forEach(BookingPageForm::padRanges);
    }

    private static void padRanges(DayRow row) {
        while (row.ranges.size() < MAX_POINTS_PER_DAY) {
            row.ranges.add(new Range());
        }
    }

    /**
     * @throws IllegalArgumentException 有勾選的星期(或選了日期的區塊)數量不在範圍內,或缺開始/結束時間
     */
    public BookingService.PageCommand toCommand() {
        normalize();
        List<BookingWindow> windows = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            DayRow row = days.get(i);
            if (!row.enabled) {
                continue; // 沒勾選的星期忽略,不管瀏覽器送來什麼數量與時間
            }
            // 星期由位置決定(第 0 列是週一),不信任瀏覽器送來的星期欄位。
            String name = dayName(i + 1);
            if (row.count < 1 || row.count > MAX_POINTS_PER_DAY) {
                throw new IllegalArgumentException(name + "的數量需在 1 到 " + MAX_POINTS_PER_DAY + " 之間");
            }
            for (int j = 0; j < row.count; j++) {
                Range range = row.ranges.get(j);
                if (range.start == null || range.end == null) {
                    throw new IllegalArgumentException(name + "第 " + (j + 1) + " 個預約點請填開始與結束時間");
                }
                windows.add(new BookingWindow(i + 1, range.start, range.end));
            }
        }
        // 指定日期:沒填日期的區塊(例如按了新增又沒填)直接略過。
        List<BookingDateWindow> dateWindows = new ArrayList<>();
        for (DayRow row : dateDays) {
            if (row == null || row.date == null) {
                continue;
            }
            if (row.count < 1 || row.count > MAX_POINTS_PER_DAY) {
                throw new IllegalArgumentException(row.date + " 的數量需在 1 到 " + MAX_POINTS_PER_DAY + " 之間");
            }
            for (int j = 0; j < row.count; j++) {
                Range range = row.ranges.get(j);
                if (range.start == null || range.end == null) {
                    throw new IllegalArgumentException(row.date + " 第 " + (j + 1) + " 個預約點請填開始與結束時間");
                }
                dateWindows.add(new BookingDateWindow(row.date, range.start, range.end));
            }
        }
        return new BookingService.PageCommand(calendarId, title, description,
                noticeHours, daysAhead, enabled, windows, perUserLimit, mode, dateWindows, location);
    }

    public static String dayName(int dayOfWeek) {
        return DAY_NAMES[dayOfWeek - 1];
    }

    public Long getCalendarId() { return calendarId; }
    public void setCalendarId(Long calendarId) { this.calendarId = calendarId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public int getNoticeHours() { return noticeHours; }
    public void setNoticeHours(int noticeHours) { this.noticeHours = noticeHours; }
    public int getDaysAhead() { return daysAhead; }
    public void setDaysAhead(int daysAhead) { this.daysAhead = daysAhead; }
    public int getPerUserLimit() { return perUserLimit; }
    public void setPerUserLimit(int perUserLimit) { this.perUserLimit = perUserLimit; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public ScheduleMode getMode() { return mode; }
    public void setMode(ScheduleMode mode) { this.mode = mode; }
    public List<DayRow> getDays() { return days; }
    public void setDays(List<DayRow> days) { this.days = days; }
    public List<DayRow> getDateDays() { return dateDays; }
    public void setDateDays(List<DayRow> dateDays) { this.dateDays = dateDays; }
}
