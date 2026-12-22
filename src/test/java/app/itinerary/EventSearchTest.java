package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import app.itinerary.booking.BookingPage;
import app.itinerary.booking.BookingService;
import app.itinerary.booking.BookingWindow;
import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.CalendarMemberRepository;
import app.itinerary.calendar.CalendarRepository;
import app.itinerary.calendar.CalendarRole;
import app.itinerary.calendar.CalendarService;
import app.itinerary.calendar.Event;
import app.itinerary.calendar.EventCommand;
import app.itinerary.calendar.EventRepository;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.Occurrence;
import app.itinerary.calendar.RecurrenceFreq;
import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
import app.itinerary.user.UserService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 日曆搜尋:只搜得到自己看得到的活動;重複活動取最近一場;預約項目沿用日曆畫面的標題規則。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EventSearchTest {

    @Autowired MockMvc mvc;
    @Autowired UserService accounts;
    @Autowired AppUserRepository users;
    @Autowired CalendarService calendars;
    @Autowired CalendarRepository calendarRepository;
    @Autowired CalendarMemberRepository memberRepository;
    @Autowired EventService events;
    @Autowired EventRepository eventRepository;
    @Autowired BookingService bookings;
    @Autowired ZoneId zone;

    private AppUser user(String email, String name) {
        TestAccounts.create(accounts, email, name);
        return users.findByEmailIgnoreCase(email).orElseThrow();
    }

    private Long personalCalendar(AppUser user) {
        return calendars.calendarList(user.getId()).get(0).getCalendar().getId();
    }

    private Event event(AppUser owner, Long calendarId, String title, String location, String description,
                        LocalDate day, RecurrenceFreq freq) {
        return events.create(owner.getId(), new EventCommand(calendarId, title, description, location, false,
                day, LocalTime.of(10, 0), day, LocalTime.of(11, 0), freq, 1, null));
    }

    /** 把活動整個往前移(資料庫裡的開始與結束);建立時不能用過去的時間,測試已經過去的活動要這樣做。 */
    private void moveBack(Event event, long days, LocalDate until) {
        Event stored = eventRepository.findById(event.getId()).orElseThrow();
        stored.setStartAt(stored.getStartAt().minus(days, ChronoUnit.DAYS));
        stored.setEndAt(stored.getEndAt().minus(days, ChronoUnit.DAYS));
        stored.setRecurrenceUntil(until);
        eventRepository.save(stored);
    }

    private List<String> titles(AppUser user, String query) {
        return events.search(user.getId(), query).stream().map(Occurrence::title).toList();
    }

    private MockHttpSession login(String email) throws Exception {
        MvcResult result = mvc.perform(post("/login").with(csrf()).param("email", email)
                .param("password", "correct-horse")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/");
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test
    void findsTitleLocationOrDescriptionIgnoringCase() {
        AppUser me = user("search.a1@example.com", "搜尋一");
        Long cal = personalCalendar(me);
        LocalDate tomorrow = LocalDate.now(zone).plusDays(1);
        event(me, cal, "Quarterly Planning 規劃會 sa1", "Room-Q sa1", "準備 Budget 資料 sa1", tomorrow, RecurrenceFreq.NONE);

        assertThat(titles(me, "QUARTERLY planning")).containsExactly("Quarterly Planning 規劃會 sa1");
        assertThat(titles(me, "room-q sa1")).hasSize(1);
        assertThat(titles(me, "budget 資料 sa1")).as("說明").hasSize(1);
        assertThat(titles(me, "沒有這個字 sa1")).isEmpty();
        assertThat(titles(me, "   ")).isEmpty();
        // % 與 _ 照字面比對,不是萬用字元
        assertThat(titles(me, "Quarterly_Planning")).isEmpty();
        assertThat(titles(me, "%")).isEmpty();
    }

    @Test
    void aRepeatingEventShowsItsNextOccurrenceAndEndedOnesTheirLast() {
        AppUser me = user("search.a2@example.com", "搜尋二");
        Long cal = personalCalendar(me);
        LocalDate today = LocalDate.now(zone);
        Event weekly = event(me, cal, "每週讀書會 sa2", null, null, today.plusDays(1), RecurrenceFreq.WEEKLY);
        moveBack(weekly, 21, null);
        Event ended = event(me, cal, "結束的課程 sa2", null, null, today.plusDays(1), RecurrenceFreq.WEEKLY);
        moveBack(ended, 35, today.minusDays(10));

        Occurrence next = events.search(me.getId(), "每週讀書會 sa2").get(0);
        assertThat(next.recurring()).isTrue();
        assertThat(next.end().toInstant()).isAfter(Instant.now());
        assertThat(next.start().toLocalDate()).isBetween(today, today.plusDays(7));

        Occurrence last = events.search(me.getId(), "結束的課程 sa2").get(0);
        assertThat(last.end().toInstant()).isBefore(Instant.now());
        assertThat(last.start().toLocalDate()).isBetween(today.minusDays(17), today.minusDays(10));
    }

    @Test
    void upcomingResultsComeBeforeEndedOnes() {
        AppUser me = user("search.a3@example.com", "搜尋三");
        Long cal = personalCalendar(me);
        LocalDate today = LocalDate.now(zone);
        Event old = event(me, cal, "順序 sa3 去年", null, null, today.plusDays(1), RecurrenceFreq.NONE);
        moveBack(old, 60, null);
        event(me, cal, "順序 sa3 後天", null, null, today.plusDays(2), RecurrenceFreq.NONE);
        event(me, cal, "順序 sa3 明天", null, null, today.plusDays(1), RecurrenceFreq.NONE);

        assertThat(titles(me, "順序 sa3")).containsExactly("順序 sa3 明天", "順序 sa3 後天", "順序 sa3 去年");
    }

    @Test
    void onlyEventsTheUserCanSeeAreFound() {
        AppUser owner = user("search.p1@example.com", "擁有者");
        AppUser viewer = user("search.p2@example.com", "唯讀成員");
        AppUser busy = user("search.p3@example.com", "只看忙碌");
        AppUser outsider = user("search.p4@example.com", "外人");
        Long shared = calendars.createSharedCalendar(owner.getId(), "共用 sp", "#16a34a").getId();
        var calendar = calendarRepository.findById(shared).orElseThrow();
        memberRepository.save(new CalendarMember(calendar, viewer, CalendarRole.VIEWER));
        memberRepository.save(new CalendarMember(calendar, busy, CalendarRole.FREE_BUSY));
        LocalDate tomorrow = LocalDate.now(zone).plusDays(1);
        event(owner, shared, "機密會議 sp", "董事會議室 sp", "併購案 sp", tomorrow, RecurrenceFreq.NONE);
        event(owner, personalCalendar(owner), "私人看診 sp", null, null, tomorrow, RecurrenceFreq.NONE);

        assertThat(titles(owner, "sp")).contains("機密會議 sp", "私人看診 sp");
        assertThat(titles(viewer, "機密會議 sp")).containsExactly("機密會議 sp");
        assertThat(titles(viewer, "私人看診 sp")).as("別人的個人行事曆").isEmpty();
        // 只看忙碌時段:用標題、地點、說明都搜不到(搜得到就等於洩漏內容)
        assertThat(titles(busy, "機密會議 sp")).isEmpty();
        assertThat(titles(busy, "董事會議室 sp")).isEmpty();
        assertThat(titles(busy, "併購案 sp")).isEmpty();
        assertThat(titles(outsider, "sp")).isEmpty();
    }

    @Test
    void bookingsFollowTheCalendarTitleRulesAndStayPrivate() throws Exception {
        AppUser owner = user("search.b1@example.com", "預約主人 sb");
        user("search.b2@example.com", "小明 sb");
        user("search.b3@example.com", "路人 sb");
        Long cal = personalCalendar(owner);
        List<BookingWindow> everyDay = java.util.stream.IntStream.rangeClosed(1, 7)
                .mapToObj(d -> new BookingWindow(d, LocalTime.of(9, 0), LocalTime.of(17, 0))).toList();
        BookingPage page = bookings.createPage(owner.getId(), new BookingService.PageCommand(cal, "諮詢時段 sb",
                null, 1, 14, true, everyDay));
        LocalDate today = LocalDate.now(zone);
        var slot = bookings.slots(page, today.plusDays(2), today.plusDays(9)).get(0);
        Long booker = users.findByEmailIgnoreCase("search.b2@example.com").orElseThrow().getId();
        bookings.bookForUser(page.getSlug(), slot.start().toLocalDateTime(), booker, null);

        // 主人:行事曆上的預約活動,標題不顯示「預約:」;同一筆預約不會因為「預約的活動」再列一次
        String ownerPage = mvc.perform(get("/search").param("q", "小明 sb").session(login("search.b1@example.com")))
                .andReturn().getResponse().getContentAsString();
        assertThat(ownerPage).contains("小明 sb").doesNotContain("預約:小明 sb").contains("1 筆");
        assertThat(events.search(owner.getId(), "小明 sb")).allSatisfy(o -> assertThat(o.title()).doesNotStartWith("預約"));

        // 預約者:只有「預約的活動」(標題是預約頁名稱,連到自己的預約頁);看不到主人行事曆的內容
        String bookerPage = mvc.perform(get("/search").param("q", "諮詢時段 sb").session(login("search.b2@example.com")))
                .andReturn().getResponse().getContentAsString();
        assertThat(bookerPage).contains("諮詢時段 sb").contains("open=/booked/").contains("1 筆");
        assertThat(events.search(booker, "小明 sb")).isEmpty();

        // 其他人:什麼都搜不到
        String strangerPage = mvc.perform(get("/search").param("q", "sb").session(login("search.b3@example.com")))
                .andReturn().getResponse().getContentAsString();
        assertThat(strangerPage).doesNotContain("諮詢時段 sb").doesNotContain("小明 sb").contains("找不到");
    }

    @Test
    void theSearchPageLinksToTheDayAndOpensTheEvent() throws Exception {
        AppUser me = user("search.w1@example.com", "網頁搜尋");
        LocalDate tomorrow = LocalDate.now(zone).plusDays(1);
        Event e = event(me, personalCalendar(me), "網頁搜尋活動 sw", "三樓 sw", null, tomorrow, RecurrenceFreq.NONE);
        MockHttpSession session = login("search.w1@example.com");

        String html = mvc.perform(get("/search").param("q", "網頁搜尋活動 SW").session(session))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("網頁搜尋活動 sw").contains("三樓 sw").contains("10:00–11:00")
                .contains("view=day").contains("date=" + tomorrow).contains("open=/events/" + e.getId() + "\"");
        assertThat(mvc.perform(get("/search").param("q", "完全不存在的字 sw").session(session))
                .andReturn().getResponse().getContentAsString())
                .contains("找不到標題、地點或說明含有「<span>完全不存在的字 sw</span>」的活動");
        // 日曆頁有搜尋欄,也會依 ?open= 打開活動
        assertThat(mvc.perform(get("/").session(session)).andReturn().getResponse().getContentAsString())
                .contains("action=\"/search\"").contains("URLSearchParams").contains("get('open')");
        mvc.perform(get("/search").param("q", "sw")).andExpect(redirectedUrl("/login"));
    }
}
