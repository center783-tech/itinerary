package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.booking.BookingDateWindow;
import app.itinerary.booking.BookingPage;
import app.itinerary.booking.BookingWindow;
import app.itinerary.booking.ScheduleMode;
import app.itinerary.calendar.Calendar;
import app.itinerary.web.BookingPageForm;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 預約頁表單:畫面上「勾選 + 數量 + 每個預約點的開始/結束」與資料庫裡「預約點清單」之間的換算。 */
class BookingPageFormTest {

    private static void setRange(BookingPageForm.DayRow row, int index, String from, String to) {
        row.getRanges().get(index).setStart(LocalTime.parse(from));
        row.getRanges().get(index).setEnd(LocalTime.parse(to));
    }

    private static BookingPageForm blank() {
        BookingPageForm form = BookingPageForm.defaults(1L);
        form.setTitle("t");
        form.getDays().forEach(d -> {
            d.setEnabled(false);
            d.setCount(0);
        });
        return form;
    }

    @Test
    void defaultsOpenWeekdaysWithThreePointsAndLockWeekendsAtZero() {
        BookingPageForm form = BookingPageForm.defaults(1L);

        assertThat(form.getMode()).isEqualTo(ScheduleMode.WEEKLY);
        assertThat(form.getDays()).extracting(BookingPageForm.DayRow::isEnabled)
                .containsExactly(true, true, true, true, true, false, false);
        assertThat(form.getDays()).extracting(BookingPageForm.DayRow::getCount).containsExactly(3, 3, 3, 3, 3, 0, 0);
        assertThat(form.getDays().getFirst().getRanges().get(1).getStart()).isEqualTo(LocalTime.of(10, 0));
        assertThat(form.getDateDays()).isEmpty();
        // 每個星期固定備好 12 列,畫面才能逐列顯示。
        assertThat(form.getDays()).allSatisfy(d -> assertThat(d.getRanges()).hasSize(BookingPageForm.MAX_POINTS_PER_DAY));
    }

    @Test
    void eachPointKeepsItsOwnStartAndEndSoLengthsCanDiffer() {
        BookingPageForm form = blank();
        BookingPageForm.DayRow monday = form.getDays().getFirst();
        monday.setEnabled(true);
        monday.setCount(2);
        setRange(monday, 0, "09:00", "10:00");
        setRange(monday, 1, "10:00", "11:30");

        List<BookingWindow> windows = form.toCommand().windows();

        assertThat(windows).containsExactly(
                new BookingWindow(1, LocalTime.of(9, 0), LocalTime.of(10, 0)),
                new BookingWindow(1, LocalTime.of(10, 0), LocalTime.of(11, 30)));
    }

    @Test
    void onlyTheFirstCountRowsAreUsedAndUncheckedDaysAreIgnored() {
        BookingPageForm form = blank();
        BookingPageForm.DayRow monday = form.getDays().getFirst();
        monday.setEnabled(true);
        monday.setCount(1);
        setRange(monday, 0, "09:00", "10:00");
        setRange(monday, 1, "13:00", "14:00"); // 超出數量,忽略
        BookingPageForm.DayRow tuesday = form.getDays().get(1);
        tuesday.setCount(5); // 沒勾選,即使送了數量也忽略
        setRange(tuesday, 0, "09:00", "10:00");

        assertThat(form.toCommand().windows()).containsExactly(new BookingWindow(1, LocalTime.of(9, 0), LocalTime.of(10, 0)));
    }

    @Test
    void weekdayCountAndTimesAreChecked() {
        BookingPageForm zero = blank();
        zero.getDays().getFirst().setEnabled(true);
        assertThatThrownBy(zero::toCommand).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("週一");

        BookingPageForm tooMany = blank();
        tooMany.getDays().getFirst().setEnabled(true);
        tooMany.getDays().getFirst().setCount(BookingPageForm.MAX_POINTS_PER_DAY + 1);
        assertThatThrownBy(tooMany::toCommand).isInstanceOf(IllegalArgumentException.class);

        BookingPageForm missing = blank();
        missing.getDays().get(2).setEnabled(true);
        missing.getDays().get(2).setCount(1);
        missing.getDays().get(2).getRanges().getFirst().setStart(LocalTime.of(9, 0));
        missing.getDays().get(2).getRanges().getFirst().setEnd(null); // 沒填結束
        assertThatThrownBy(missing::toCommand).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("週三");
    }

    @Test
    void datePointsComeFromTheDateRowsAndRowsWithoutADateAreSkipped() {
        BookingPageForm form = blank();
        form.setMode(ScheduleMode.DATES);
        BookingPageForm.DayRow dated = new BookingPageForm.DayRow();
        dated.setDate(LocalDate.of(2030, 6, 18));
        dated.setCount(2);
        form.getDateDays().add(dated);
        form.getDateDays().add(new BookingPageForm.DayRow()); // 按了新增卻沒選日期
        form.normalize();
        setRange(dated, 0, "14:00", "14:30");
        setRange(dated, 1, "16:00", "17:00");

        var command = form.toCommand();

        assertThat(command.mode()).isEqualTo(ScheduleMode.DATES);
        assertThat(command.dateWindows()).containsExactly(
                new BookingDateWindow(LocalDate.of(2030, 6, 18), LocalTime.of(14, 0), LocalTime.of(14, 30)),
                new BookingDateWindow(LocalDate.of(2030, 6, 18), LocalTime.of(16, 0), LocalTime.of(17, 0)));
    }

    @Test
    void aDateRowWithAMissingTimeIsRejected() {
        BookingPageForm form = blank();
        BookingPageForm.DayRow dated = new BookingPageForm.DayRow();
        dated.setDate(LocalDate.of(2030, 6, 18));
        dated.setCount(1);
        form.getDateDays().add(dated);
        form.normalize();

        assertThatThrownBy(form::toCommand).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("2030-06-18");
    }

    @Test
    void editingRestoresCountsTimesModeAndDropsPastDates() {
        BookingPage page = new BookingPage(null, new Calendar("c", "#000000", null, false), "slug");
        page.setTitle("t");
        page.setMode(ScheduleMode.DATES);
        // 故意不照順序放,表單要排好。
        page.getWindows().add(new BookingWindow(3, LocalTime.of(10, 30), LocalTime.of(11, 0)));
        page.getWindows().add(new BookingWindow(3, LocalTime.of(9, 0), LocalTime.of(10, 0)));
        page.getDateWindows().add(new BookingDateWindow(LocalDate.of(2030, 6, 20), LocalTime.of(9, 0), LocalTime.of(10, 0)));
        page.getDateWindows().add(new BookingDateWindow(LocalDate.of(2030, 6, 18), LocalTime.of(15, 0), LocalTime.of(16, 0)));
        page.getDateWindows().add(new BookingDateWindow(LocalDate.of(2030, 6, 1), LocalTime.of(9, 0), LocalTime.of(10, 0))); // 已過去

        BookingPageForm form = BookingPageForm.from(page, LocalDate.of(2030, 6, 17));

        assertThat(form.getMode()).isEqualTo(ScheduleMode.DATES);
        BookingPageForm.DayRow wednesday = form.getDays().get(2);
        assertThat(wednesday.isEnabled()).isTrue();
        assertThat(wednesday.getCount()).isEqualTo(2);
        assertThat(wednesday.getRanges().get(0).getStart()).isEqualTo(LocalTime.of(9, 0));
        assertThat(wednesday.getRanges().get(1).getEnd()).isEqualTo(LocalTime.of(11, 0));
        assertThat(form.getDays().getFirst().isEnabled()).isFalse();
        assertThat(form.getDays().getFirst().getCount()).isZero();

        assertThat(form.getDateDays()).extracting(BookingPageForm.DayRow::getDate)
                .containsExactly(LocalDate.of(2030, 6, 18), LocalDate.of(2030, 6, 20));
        assertThat(form.getDateDays().getFirst().getCount()).isEqualTo(1);
    }

    private static List<String> summaries(LocalDate today, int days) {
        return BookingPageForm.weekdayDates(today, days).stream().map(BookingPageForm.WeekdayDates::summary).toList();
    }

    @Test
    void eachWeekdayListsItsDatesWithinTheOpenDays() {
        // 2026-12-19 是週六。開放 14 天 = 12/19 到 1/2(含頭尾):週一是 12/21 與 12/28。
        assertThat(summaries(LocalDate.of(2026, 12, 19), 14)).containsExactly(
                "日期 12/21, 12/28",      // 週一
                "日期 12/22, 12/29",      // 週二
                "日期 12/23, 12/30",      // 週三
                "日期 12/24, 12/31",      // 週四
                "日期 12/25, 1/1",        // 週五(跨年)
                "日期 12/19, 12/26, 1/2", // 週六:今天本身算,第 14 天也算
                "日期 12/20, 12/27");     // 週日
    }

    @Test
    void theWindowFollowsTheNumberOfDays() {
        LocalDate saturday = LocalDate.of(2026, 12, 19);

        // 0 天:只有今天,其他星期都沒有。
        assertThat(summaries(saturday, 0)).containsExactly(
                "這段期間沒有", "這段期間沒有", "這段期間沒有", "這段期間沒有", "這段期間沒有", "日期 12/19", "這段期間沒有");
        // 7 天:剛好一週,今天(週六)與下週六都在範圍內。
        assertThat(summaries(saturday, 7).get(5)).isEqualTo("日期 12/19, 12/26");
        // 6 天:下週六是第 7 天,就不在範圍內。
        assertThat(summaries(saturday, 6).get(5)).isEqualTo("日期 12/19");
        // 不合理的天數不會出錯。
        assertThat(summaries(saturday, -5).get(5)).isEqualTo("日期 12/19");
    }

    @Test
    void manyDatesAreCollapsedToEightAndTheFullListIsKept() {
        // 365 天內有 53 個週六:收起時只列前 8 個,完整清單另外保留,給「查看更多」展開用。
        BookingPageForm.WeekdayDates saturdays = BookingPageForm.weekdayDates(LocalDate.of(2026, 12, 19), 365).get(5);

        assertThat(saturdays.count()).isEqualTo(53);
        assertThat(saturdays.isMore()).isTrue();
        assertThat(saturdays.summary()).isEqualTo("日期 12/19, 12/26, 1/2, 1/9, 1/16, 1/23, 1/30, 2/6 …");
        assertThat(saturdays.full()).startsWith("日期 12/19, 12/26, 1/2").endsWith(" 12/18").doesNotContain("…");
        assertThat(saturdays.full().substring("日期 ".length()).split(", ")).hasSize(53); // 53 個日期,一個都沒少,逗號隔開
    }

    @Test
    void upToEightDatesNeedNoButton() {
        // 49 天內剛好 8 個週六(第 0、7、…、49 天):全部直接列出,沒有「查看更多」。
        BookingPageForm.WeekdayDates eight = BookingPageForm.weekdayDates(LocalDate.of(2026, 12, 19), 49).get(5);
        assertThat(eight.count()).isEqualTo(8);
        assertThat(eight.isMore()).isFalse();
        assertThat(eight.summary()).isEqualTo(eight.full()).doesNotContain("…");

        // 再多一週(56 天)就有 9 個,需要按鈕。
        BookingPageForm.WeekdayDates nine = BookingPageForm.weekdayDates(LocalDate.of(2026, 12, 19), 56).get(5);
        assertThat(nine.count()).isEqualTo(9);
        assertThat(nine.isMore()).isTrue();
        assertThat(nine.summary()).endsWith(" …");
        assertThat(nine.full()).doesNotContain("…").endsWith(" 2/13");
    }

    /** 週四(第 4 個)勾選、設定這些開始時間的 7 個星期設定。 */
    private static List<BookingPageForm.DayRow> thursdayAt(LocalTime... starts) {
        List<BookingPageForm.DayRow> week = new java.util.ArrayList<>();
        for (int i = 0; i < 7; i++) {
            week.add(new BookingPageForm.DayRow());
        }
        BookingPageForm.DayRow thursday = week.get(3);
        thursday.setEnabled(true);
        thursday.setCount(starts.length);
        for (LocalTime start : starts) {
            BookingPageForm.Range r = new BookingPageForm.Range();
            r.setStart(start);
            r.setEnd(start.plusHours(1));
            thursday.getRanges().add(r);
        }
        return week;
    }

    @Test
    void todayIsLeftOutOnceEveryPointOfTheDayHasStarted() {
        LocalDate thursday = LocalDate.of(2026, 12, 24); // 週四

        // 現在 10:30,週四只有 09:00 那一格:今天約不到了,只列下週起。
        assertThat(BookingPageForm.weekdayDates(thursday, LocalTime.of(10, 30), 14, thursdayAt(LocalTime.of(9, 0)))
                .get(3).summary()).isEqualTo("日期 12/31, 1/7");
        // 正好 09:00 也算已開始。
        assertThat(BookingPageForm.weekdayDates(thursday, LocalTime.of(9, 0), 14, thursdayAt(LocalTime.of(9, 0)))
                .get(3).summary()).isEqualTo("日期 12/31, 1/7");
        // 還有 14:00 那格沒過:今天保留。
        assertThat(BookingPageForm.weekdayDates(thursday, LocalTime.of(10, 30), 14,
                thursdayAt(LocalTime.of(9, 0), LocalTime.of(14, 0))).get(3).summary()).isEqualTo("日期 12/24, 12/31, 1/7");
        // 早上 08:00 還沒到 09:00:今天保留。
        assertThat(BookingPageForm.weekdayDates(thursday, LocalTime.of(8, 0), 14, thursdayAt(LocalTime.of(9, 0)))
                .get(3).summary()).isEqualTo("日期 12/24, 12/31, 1/7");
        // 其他星期不受影響;今天沒勾選的星期照舊列出今天。
        assertThat(BookingPageForm.weekdayDates(thursday, LocalTime.of(10, 30), 14, thursdayAt(LocalTime.of(9, 0)))
                .get(4).summary()).isEqualTo("日期 12/25, 1/1");
        assertThat(BookingPageForm.weekdayDates(thursday, LocalTime.of(23, 0), 14, thursdayAt())
                .get(3).summary()).isEqualTo("日期 12/24, 12/31, 1/7");
    }
}