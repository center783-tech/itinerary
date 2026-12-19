package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.calendar.Calendar;
import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.CalendarMemberRepository;
import app.itinerary.calendar.CalendarRepository;
import app.itinerary.calendar.CalendarRole;
import app.itinerary.calendar.CalendarService;
import app.itinerary.calendar.EventCommand;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.RecurrenceFreq;
import app.itinerary.ics.IcsService;
import app.itinerary.user.AppUser;
import app.itinerary.user.UserService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class IcsTest {

    private static final LocalDate DAY = LocalDate.now(ZoneId.of("Asia/Taipei")).plusDays(20);

    @Autowired UserService users;
    @Autowired CalendarService calendars;
    @Autowired CalendarRepository calendarRows;
    @Autowired CalendarMemberRepository memberRows;
    @Autowired EventService events;
    @Autowired IcsService ics;

    private Long personal(AppUser u) {
        return calendars.calendarList(u.getId()).getFirst().getCalendar().getId();
    }

    private void event(AppUser u, Long calendarId, String title, boolean allDay, RecurrenceFreq freq, int interval, LocalDate until) {
        events.create(u.getId(), new EventCommand(calendarId, title, "第一行\n第二行, 含逗號;分號", "台北, 信義區", allDay,
                DAY, allDay ? null : LocalTime.of(9, 0), allDay ? DAY.plusDays(1) : DAY, allDay ? null : LocalTime.of(10, 30),
                freq, interval, until));
    }

    private String feedOf(AppUser u) {
        return ics.feed(users.icsToken(u.getId()));
    }

    @Test
    void timedEventIsWrittenInUtcWithEscapedText() {
        AppUser u = users.register("ics1@example.com", "secret-pass", "小明");
        event(u, personal(u), "會議, 重要;事項", false, RecurrenceFreq.NONE, 1, null);

        String feed = feedOf(u);

        assertThat(feed).startsWith("BEGIN:VCALENDAR\r\n").endsWith("END:VCALENDAR\r\n");
        assertThat(feed).contains("VERSION:2.0", "BEGIN:VEVENT", "END:VEVENT");
        // 台北 09:00 = UTC 01:00;10:30 = 02:30。
        assertThat(feed).contains("DTSTART:" + DAY.toString().replace("-", "") + "T010000Z");
        assertThat(feed).contains("DTEND:" + DAY.toString().replace("-", "") + "T023000Z");
        assertThat(feed).contains("SUMMARY:會議\\, 重要\\;事項");
        assertThat(feed).contains("LOCATION:台北\\, 信義區");
        assertThat(feed).contains("DESCRIPTION:第一行\\n第二行\\, 含逗號\\;分號");
        assertThat(feed).doesNotContain("RRULE");
    }

    @Test
    void allDayEventUsesDatesAndAnExclusiveEnd() {
        AppUser u = users.register("ics2@example.com", "secret-pass", "小華");
        event(u, personal(u), "旅行", true, RecurrenceFreq.NONE, 1, null);

        String feed = feedOf(u);

        // 表單填的是最後一天(DAY + 1),iCalendar 的結束是不含的,所以是 DAY + 2。
        assertThat(feed).contains("DTSTART;VALUE=DATE:" + DAY.toString().replace("-", ""));
        assertThat(feed).contains("DTEND;VALUE=DATE:" + DAY.plusDays(2).toString().replace("-", ""));
    }

    @Test
    void recurringEventsBecomeRrules() {
        AppUser u = users.register("ics3@example.com", "secret-pass", "小美");
        event(u, personal(u), "每兩週", false, RecurrenceFreq.WEEKLY, 2, DAY.plusDays(60));

        String feed = feedOf(u);

        // 重複到的那天(當地)結束前一秒,換成 UTC:前一天 15:59:59。
        assertThat(feed).contains("RRULE:FREQ=WEEKLY;INTERVAL=2;UNTIL="
                + DAY.plusDays(60).toString().replace("-", "") + "T155959Z");
    }

    @Test
    void monthEndRulesMatchHowTheCalendarClampsShortMonths() {
        // 這兩個是會讓匯出結果和畫面不一致的案例,直接測規則字串。
        app.itinerary.calendar.Event jan31 = new app.itinerary.calendar.Event(null, null);
        jan31.setTimeZone("Asia/Taipei");
        jan31.setStartAt(LocalDate.of(2031, 1, 31).atTime(9, 0).atZone(ZoneId.of("Asia/Taipei")).toInstant());
        jan31.setEndAt(LocalDate.of(2031, 1, 31).atTime(10, 0).atZone(ZoneId.of("Asia/Taipei")).toInstant());
        jan31.setRecurrenceFreq(RecurrenceFreq.MONTHLY);
        assertThat(IcsService.rrule(jan31)).isEqualTo("FREQ=MONTHLY;BYMONTHDAY=28,29,30,31;BYSETPOS=-1");

        app.itinerary.calendar.Event leap = new app.itinerary.calendar.Event(null, null);
        leap.setTimeZone("Asia/Taipei");
        leap.setStartAt(LocalDate.of(2032, 2, 29).atTime(9, 0).atZone(ZoneId.of("Asia/Taipei")).toInstant());
        leap.setEndAt(LocalDate.of(2032, 2, 29).atTime(10, 0).atZone(ZoneId.of("Asia/Taipei")).toInstant());
        leap.setRecurrenceFreq(RecurrenceFreq.YEARLY);
        assertThat(IcsService.rrule(leap)).isEqualTo("FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=28,29;BYSETPOS=-1");

        app.itinerary.calendar.Event ordinary = new app.itinerary.calendar.Event(null, null);
        ordinary.setTimeZone("Asia/Taipei");
        ordinary.setStartAt(LocalDate.of(2031, 1, 15).atTime(9, 0).atZone(ZoneId.of("Asia/Taipei")).toInstant());
        ordinary.setEndAt(LocalDate.of(2031, 1, 15).atTime(10, 0).atZone(ZoneId.of("Asia/Taipei")).toInstant());
        ordinary.setRecurrenceFreq(RecurrenceFreq.MONTHLY);
        assertThat(IcsService.rrule(ordinary)).isEqualTo("FREQ=MONTHLY");
    }

    @Test
    void freeBusyCalendarsOnlyShowBusyAndHiddenCalendarsAreLeftOut() {
        AppUser owner = users.register("ics4@example.com", "secret-pass", "主人");
        AppUser viewer = users.register("ics5@example.com", "secret-pass", "旁人");
        Calendar shared = calendarRows.save(new Calendar("機密", "#ff8800", owner, false));
        memberRows.save(new CalendarMember(shared, owner, CalendarRole.OWNER));
        CalendarMember busyMember = memberRows.save(new CalendarMember(shared, viewer, CalendarRole.FREE_BUSY));
        event(owner, shared.getId(), "不能公開的標題", false, RecurrenceFreq.NONE, 1, null);

        String seen = feedOf(viewer);
        assertThat(seen).contains("SUMMARY:忙碌").doesNotContain("不能公開的標題").doesNotContain("LOCATION").doesNotContain("DESCRIPTION");

        busyMember.setVisible(false);
        assertThat(feedOf(viewer)).doesNotContain("BEGIN:VEVENT");
    }

    @Test
    void longLinesAreFoldedByBytesWithoutSplittingACharacter() {
        String folded = IcsService.fold("SUMMARY:" + "字".repeat(60));

        for (String physical : folded.split("\r\n")) {
            assertThat(physical.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75);
        }
        // 把換行與開頭的空白拿掉後內容要完整、沒有亂碼。
        assertThat(folded.replace("\r\n ", "")).isEqualTo("SUMMARY:" + "字".repeat(60));
    }

    @Test
    void tokensAreStableUntilRegeneratedAndTheOldOneStopsWorking() {
        AppUser u = users.register("ics6@example.com", "secret-pass", "代號");

        String first = users.icsToken(u.getId());
        assertThat(users.icsToken(u.getId())).isEqualTo(first);
        assertThat(ics.feed(first)).startsWith("BEGIN:VCALENDAR");

        String second = users.regenerateIcsToken(u.getId());
        assertThat(second).isNotEqualTo(first).hasSizeGreaterThanOrEqualTo(30);
        assertThat(ics.feed(second)).startsWith("BEGIN:VCALENDAR");
        assertThatThrownBy(() -> ics.feed(first)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> ics.feed("no-such-token")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void personalCalendarEventsOfSeveralPeopleStayApart() {
        AppUser a = users.register("ics7@example.com", "secret-pass", "甲");
        AppUser b = users.register("ics8@example.com", "secret-pass", "乙");
        event(a, personal(a), "甲的事", false, RecurrenceFreq.NONE, 1, null);

        assertThat(feedOf(a)).contains("甲的事");
        assertThat(feedOf(b)).doesNotContain("甲的事");
        assertThat(List.of(feedOf(a), feedOf(b))).hasSize(2);
    }
}
