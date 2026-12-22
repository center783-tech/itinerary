package app.itinerary;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import app.itinerary.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 從網頁一路走完共用行事曆與公開預約,用真實時鐘,所以日期都相對今天。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SharingBookingFlowTest {

    private static final LocalDate TOMORROW = LocalDate.now(ZoneId.of("Asia/Taipei")).plusDays(1);

    @Autowired MockMvc mvc;
    @Autowired UserService accountService;

    private MockHttpSession signUpAndLogin(String email, String name) throws Exception {
        TestAccounts.create(accountService, email, name);
        MvcResult login = mvc.perform(post("/login").with(csrf())
                .param("email", email).param("password", "correct-horse")).andReturn();
        return (MockHttpSession) login.getRequest().getSession(false);
    }

    private static String find(String html, String regex) {
        Matcher m = Pattern.compile(regex).matcher(html);
        if (!m.find()) {
            throw new AssertionError("找不到 " + regex + " 於:\n" + html);
        }
        return m.group(1);
    }

    private String body(MockMvc mvc, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    /** 每天三個預約點 09–10、10–11、11–12,不用提前、開放 30 天,這樣任何時候跑測試都有明天的時段。 */
    private MockHttpServletRequestBuilder createPage(MockHttpSession session, String calendarId, String title) {
        MockHttpServletRequestBuilder request = post("/booking").session(session).with(csrf())
                .param("calendarId", calendarId).param("title", title).param("description", "歡迎預約")
                .param("noticeHours", "0").param("daysAhead", "30")
                .param("mode", "WEEKLY").param("enabled", "true");
        return everyDayThreePoints(request);
    }

    private static MockHttpServletRequestBuilder everyDayThreePoints(MockHttpServletRequestBuilder request) {
        for (int i = 0; i < 7; i++) {
            request.param("days[" + i + "].enabled", "true").param("days[" + i + "].count", "3");
            for (int j = 0; j < 3; j++) {
                // 瀏覽器的 time 欄位送出的是補零的 HH:mm,例如 09:00。
                request.param("days[" + i + "].ranges[" + j + "].start", "%02d:00".formatted(9 + j))
                        .param("days[" + i + "].ranges[" + j + "].end", "%02d:00".formatted(10 + j));
            }
        }
        return request;
    }
    @Test
    void everyPageIncludingBookingNeedsLogin() throws Exception {
        mvc.perform(get("/booking")).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/calendars")).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/book/does-not-exist")).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/booked/does-not-exist")).andExpect(redirectedUrl("/login"));

        MockHttpSession someone = signUpAndLogin("flow.login.check@example.com", "檢查者");
        mvc.perform(get("/book/does-not-exist").session(someone)).andExpect(status().isNotFound());
        mvc.perform(get("/booked/does-not-exist").session(someone)).andExpect(status().isNotFound());
    }

    @Test
    void shareACalendarInviteAndAccept() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.share.owner@example.com", "小主");
        MockHttpSession guest = signUpAndLogin("flow.share.guest@example.com", "小客");

        MvcResult created = mvc.perform(post("/calendars").session(owner).with(csrf())
                        .param("name", "週末出遊").param("color", "#ff8800"))
                .andExpect(redirectedUrlPattern("/calendars/*")).andReturn();
        String settingsUrl = created.getResponse().getRedirectedUrl();

        mvc.perform(post(settingsUrl + "/invitations").session(owner).with(csrf())
                        .param("email", "flow.share.guest@example.com").param("role", "EDITOR"))
                .andExpect(redirectedUrl(settingsUrl));
        mvc.perform(get(settingsUrl).session(owner))
                .andExpect(content().string(containsString("flow.share.guest@example.com")))
                .andExpect(content().string(containsString("等待接受")));

        // 對方的首頁出現邀請提示,接受之後行事曆出現在側欄。
        mvc.perform(get("/").session(guest)).andExpect(content().string(containsString("1 個行事曆邀請")));
        String invitationId = find(body(mvc, get("/calendars").session(guest)), "/invitations/(\\d+)/accept");
        mvc.perform(post("/invitations/" + invitationId + "/accept").session(guest).with(csrf()))
                .andExpect(redirectedUrl("/calendars"));
        mvc.perform(get("/").session(guest))
                .andExpect(content().string(containsString("週末出遊")))
                .andExpect(content().string(not(containsString("個行事曆邀請"))));
    }

    @Test
    void nonOwnerCannotManageAndOutsidersGetNotFound() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.perm.owner@example.com", "擁有者");
        MockHttpSession outsider = signUpAndLogin("flow.perm.outsider@example.com", "外人");
        String settingsUrl = mvc.perform(post("/calendars").session(owner).with(csrf())
                        .param("name", "機密").param("color", "#112233"))
                .andReturn().getResponse().getRedirectedUrl();

        mvc.perform(get(settingsUrl).session(outsider)).andExpect(status().isNotFound());
        mvc.perform(post(settingsUrl + "/delete").session(outsider).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(settingsUrl + "/invitations").session(outsider).with(csrf())
                .param("email", "x@example.com").param("role", "VIEWER")).andExpect(status().isNotFound());
    }

    @Test
    void invalidColorShowsAnErrorInsteadOfSaving() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.color@example.com", "顏色");

        mvc.perform(post("/calendars").session(owner).with(csrf())
                        .param("name", "壞顏色").param("color", "red;background:url(x)"))
                .andExpect(redirectedUrl("/calendars"));
        mvc.perform(get("/calendars").session(owner))
                .andExpect(content().string(not(containsString("壞顏色"))));
    }

    @Test
    void fullBookingJourney() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.book.owner@example.com", "預約主人");
        MockHttpSession guest = signUpAndLogin("flow.book.guest@example.com", "小華");
        MockHttpSession late = signUpAndLogin("flow.book.late@example.com", "晚到");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");

        String pageUrl = mvc.perform(createPage(owner, calendarId, "三十分鐘聊聊"))
                .andExpect(redirectedUrlPattern("/booking/*")).andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");

        // 沒登入看不到預約頁;登入後看得到時段與「每個帳號最多預約 1 個時段」。
        mvc.perform(get("/book/" + slug)).andExpect(redirectedUrl("/login"));
        String bookingPage = body(mvc, get("/book/" + slug).session(guest));
        org.assertj.core.api.Assertions.assertThat(bookingPage)
                .contains("三十分鐘聊聊").contains("歡迎預約").contains("每個帳號最多預約 1 個時段");
        String startParam = TOMORROW + "T09:00";
        // 確認頁不用再填姓名與 Email,直接顯示帳號的資料。
        mvc.perform(get("/book/" + slug + "/confirm").param("start", startParam).session(guest))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("確認預約")))
                .andExpect(content().string(containsString("flow.book.guest@example.com")))
                .andExpect(content().string(not(containsString("name=\"email\""))));

        // 預約成功。
        String bookedUrl = mvc.perform(post("/book/" + slug).session(guest).with(csrf())
                        .param("start", startParam).param("note", "想請教"))
                .andExpect(redirectedUrlPattern("/booked/*")).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(bookedUrl).session(guest)).andExpect(content().string(containsString("預約完成")))
                .andExpect(content().string(containsString("flow.book.guest@example.com")));

        // 主人的日曆上出現這筆預約,主人的管理頁列出它,主人也看得到預約完成頁。
        mvc.perform(get("/").session(owner).param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(content().string(containsString("小華")))
                .andExpect(content().string(not(containsString("預約:小華"))));
        mvc.perform(get(pageUrl).session(owner)).andExpect(content().string(containsString("flow.book.guest@example.com")));
        mvc.perform(get(bookedUrl).session(owner)).andExpect(status().isOk());
        // 別人就算拿到網址也看不到、取消不了。
        mvc.perform(get(bookedUrl).session(late)).andExpect(status().isNotFound());
        mvc.perform(post(bookedUrl + "/cancel").session(late).with(csrf())).andExpect(status().isNotFound());

        // 已達每個帳號 1 個的上限:預約頁不再列時段,改顯示自己的預約;直接送出也被擋。
        String afterBooking = body(mvc, get("/book/" + slug).session(guest));
        org.assertj.core.api.Assertions.assertThat(afterBooking)
                .contains("你的預約(1 / 1)").contains("你已達上限").doesNotContain(TOMORROW + "T10:00");
        mvc.perform(get("/book/" + slug + "/confirm").param("start", TOMORROW + "T10:00").session(guest))
                .andExpect(redirectedUrl("/book/" + slug));
        mvc.perform(post("/book/" + slug).session(guest).with(csrf()).param("start", TOMORROW + "T10:00"))
                .andExpect(redirectedUrl("/book/" + slug));
        mvc.perform(get("/").session(owner).param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(content().string(containsString("小華")))
                .andExpect(content().string(not(containsString("預約:小華"))));

        // 同一時段第二個人預約:被擋下並回到預約頁;他可以改約別的時段。
        mvc.perform(post("/book/" + slug).session(late).with(csrf()).param("start", startParam))
                .andExpect(redirectedUrl("/book/" + slug));
        mvc.perform(post("/book/" + slug).session(late).with(csrf()).param("start", TOMORROW + "T11:00"))
                .andExpect(redirectedUrlPattern("/booked/*"));

        // 預約者取消:時段釋出,活動消失,連結失效,而且可以再約一次。
        mvc.perform(post(bookedUrl + "/cancel").session(guest).with(csrf()))
                .andExpect(status().isOk()).andExpect(content().string(containsString("預約已取消")));
        mvc.perform(get(bookedUrl).session(guest)).andExpect(status().isNotFound());
        mvc.perform(get("/").session(owner).param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(content().string(not(containsString("小華"))));
        mvc.perform(post("/book/" + slug).session(guest).with(csrf()).param("start", TOMORROW + "T10:00"))
                .andExpect(redirectedUrlPattern("/booked/*"));
    }

    /** 日曆 HTML 裡「預約的活動」(連到 /booked/ 的那種)有幾個。 */
    private static int bookingEntries(String html) {
        return html.split("href=\"/booked/", -1).length - 1;
    }

    /** 日曆 HTML 裡「行事曆上的活動」(連到 /events/數字 的那種)有幾個。 */
    private static int calendarEntries(String html) {
        return java.util.regex.Pattern.compile("href=\"/events/\\d+\"").matcher(html).results().mapToInt(m -> 1).sum();
    }

    @Test
    void bookersOwnBookingsShowOnTheirCalendarWithACancelLink() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.mine.owner@example.com", "預約頁主人");
        MockHttpSession guest = signUpAndLogin("flow.mine.guest@example.com", "預約的人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        String pageUrl = mvc.perform(createPage(owner, calendarId, "我的預約測試頁"))
                .andExpect(redirectedUrlPattern("/booking/*")).andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");

        // 還沒預約:預約者的日曆上沒有。
        mvc.perform(get("/").session(guest).param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(content().string(not(containsString("href=\"/booked/"))));

        String bookedUrl = mvc.perform(post("/book/" + slug).session(guest).with(csrf())
                        .param("start", TOMORROW + "T09:00"))
                .andExpect(redirectedUrlPattern("/booked/*")).andReturn().getResponse().getRedirectedUrl();

        // 預約者:只有一筆「預約的活動」(標題就是預約頁名稱,沒有「預約:」前綴),連到自己的預約頁可查看與取消;
        // 看不到主人行事曆上的活動內容(不是那個行事曆的成員)。
        String html = body(mvc, get("/").session(guest).param("view", "day").param("date", TOMORROW.toString()));
        org.assertj.core.api.Assertions.assertThat(html).contains("我的預約測試頁").contains("href=\"" + bookedUrl + "\"")
                .doesNotContain("預約:我的預約測試頁").doesNotContain("預約:預約的人");
        org.assertj.core.api.Assertions.assertThat(bookingEntries(html)).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(calendarEntries(html)).isZero();
        mvc.perform(get("/").session(guest).param("view", "month").param("date", TOMORROW.toString()))
                .andExpect(content().string(containsString("href=\"" + bookedUrl + "\"")));

        // 預約頁主人:同一筆預約有兩個項目 —— 行事曆上的活動(唯讀)與預約的活動(可取消),都只標預約者姓名(沒有「預約:」前綴)。
        String ownerHtml = body(mvc, get("/").session(owner).param("view", "day").param("date", TOMORROW.toString()));
        org.assertj.core.api.Assertions.assertThat(ownerHtml).contains("預約的人").doesNotContain("預約:預約的人")
                .doesNotContain("預約:我的預約測試頁");
        org.assertj.core.api.Assertions.assertThat(calendarEntries(ownerHtml)).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(bookingEntries(ownerHtml)).isEqualTo(1);

        // 主人自己預約自己的預約頁:兩筆預約各兩個項目(共 2 個行事曆活動 + 2 個預約的活動,同一筆不重複)。
        String ownBookedUrl = mvc.perform(post("/book/" + slug).session(owner).with(csrf())
                        .param("start", TOMORROW + "T10:00"))
                .andExpect(redirectedUrlPattern("/booked/*")).andReturn().getResponse().getRedirectedUrl();
        String ownerAfter = body(mvc, get("/").session(owner).param("view", "day").param("date", TOMORROW.toString()));
        org.assertj.core.api.Assertions.assertThat(calendarEntries(ownerAfter)).isEqualTo(2);
        org.assertj.core.api.Assertions.assertThat(bookingEntries(ownerAfter)).isEqualTo(2);
        org.assertj.core.api.Assertions.assertThat(ownerAfter).contains("href=\"" + ownBookedUrl + "\"");

        // 行事曆上的預約活動唯讀:能打開看,但不能修改或刪除(只能到預約頁取消),連主人自己也一樣。
        String eventId = find(ownerAfter, "/events/(\\d+)\"");
        String eventPage = body(mvc, get("/events/" + eventId).session(owner));
        org.assertj.core.api.Assertions.assertThat(eventPage).contains("這是預約產生的活動").doesNotContain("刪除活動");
        mvc.perform(post("/events/" + eventId).session(owner).with(csrf()).param("title", "亂改")
                        .param("calendarId", calendarId).param("startDate", TOMORROW.toString())
                        .param("endDate", TOMORROW.toString()).param("startTime", "09:00").param("endTime", "10:00")
                        .param("freq", "NONE"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/events/" + eventId + "/delete").session(owner).with(csrf()))
                .andExpect(status().isForbidden());

        // 點「預約的活動」彈出的視窗內容(簡約):預約頁名稱、時間、預約者 + 取消預約;只有預約者與預約頁管理者讀得到,
        // 而且只是片段(沒有整頁版面)。
        String panel = body(mvc, get(bookedUrl + "/panel").session(guest));
        org.assertj.core.api.Assertions.assertThat(panel).contains("我的預約測試頁").contains("預約的人")
                .contains("取消預約").contains(bookedUrl + "/cancel").doesNotContain("<html");
        mvc.perform(get(bookedUrl + "/panel").session(owner)).andExpect(status().isOk());
        MockHttpSession outsider = signUpAndLogin("flow.mine.outsider@example.com", "外人");
        mvc.perform(get(bookedUrl + "/panel").session(outsider)).andExpect(status().isNotFound());
        mvc.perform(get(bookedUrl + "/panel")).andExpect(redirectedUrl("/login"));

        // 視窗裡的說明可以編輯:預約者與預約頁主人都能改,存好後視窗內容更新、
        // 行事曆上預約活動的說明欄一起更新;太長會留在視窗顯示錯誤;外人 404。
        mvc.perform(post(bookedUrl + "/note").session(guest).with(csrf()).param("note", "想多聊聊網站"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("想多聊聊網站")))
                .andExpect(content().string(containsString("已儲存")))
                .andExpect(content().string(not(containsString("<html"))));
        org.assertj.core.api.Assertions.assertThat(body(mvc, get(bookedUrl + "/panel").session(owner)))
                .contains("想多聊聊網站");
        String noteEventId = find(body(mvc, get("/").session(owner).param("view", "day").param("date", TOMORROW.toString())),
                "/events/(\\d+)\"");
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/events/" + noteEventId).session(owner)))
                .contains("備註:想多聊聊網站");
        mvc.perform(post(bookedUrl + "/note").session(owner).with(csrf()).param("note", "主人補充"))
                .andExpect(content().string(containsString("主人補充")));
        mvc.perform(post(bookedUrl + "/note").session(guest).with(csrf()).param("note", "字".repeat(1001)))
                .andExpect(content().string(containsString("說明最多 1000 字")));
        mvc.perform(post(bookedUrl + "/note").session(outsider).with(csrf()).param("note", "亂改"))
                .andExpect(status().isNotFound());
        mvc.perform(post(bookedUrl + "/note").session(guest).with(csrf()).param("note", ""))
                .andExpect(content().string(not(containsString("備註"))));

        // 預約取消後,兩個項目都消失。
        mvc.perform(post(bookedUrl + "/cancel").session(guest).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/").session(guest).param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(content().string(not(containsString("href=\"/booked/"))));
        String afterCancel = body(mvc, get("/").session(owner).param("view", "day").param("date", TOMORROW.toString()));
        org.assertj.core.api.Assertions.assertThat(afterCancel).doesNotContain("預約的人").doesNotContain("預約:預約的人");
    }

    @Test
    void sidebarCheckboxesControlTheCalendarEventAndTheBookingEntrySeparately() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.side.owner@example.com", "側欄主人");
        MockHttpSession guest = signUpAndLogin("flow.side.guest@example.com", "預約的人");
        MockHttpSession stranger = signUpAndLogin("flow.side.stranger@example.com", "路人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        String pageUrl = mvc.perform(createPage(owner, calendarId, "側欄測試頁"))
                .andExpect(redirectedUrlPattern("/booking/*")).andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");
        String pageId = pageUrl.substring(pageUrl.lastIndexOf('/') + 1);
        mvc.perform(post("/book/" + slug).session(guest).with(csrf()).param("start", TOMORROW + "T09:00"))
                .andExpect(redirectedUrlPattern("/booked/*"));
        String dayUrl = "/";

        // 兩邊都勾選(預設):各一個項目 —— 行事曆上的活動 + 預約的活動。沒有預約頁的人看不到「預約頁」這一區。
        String home = body(mvc, get(dayUrl).session(owner).param("view", "day").param("date", TOMORROW.toString()));
        org.assertj.core.api.Assertions.assertThat(home).contains("側欄測試頁").contains("/booking/" + pageId + "/visible");
        org.assertj.core.api.Assertions.assertThat(calendarEntries(home)).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(bookingEntries(home)).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/").session(stranger))).doesNotContain("<h2>預約頁</h2>")
                .doesNotContain("側欄測試頁");

        // 取消勾選「預約頁」:只有預約的活動消失,行事曆上的活動還在;預約頁本身與預約資料都還在。
        mvc.perform(post("/booking/" + pageId + "/visible").session(owner).with(csrf())
                        .param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(redirectedUrl("/?view=day&date=" + TOMORROW));
        String pageOff = body(mvc, get(dayUrl).session(owner).param("view", "day").param("date", TOMORROW.toString()));
        org.assertj.core.api.Assertions.assertThat(pageOff).contains("側欄測試頁");
        org.assertj.core.api.Assertions.assertThat(calendarEntries(pageOff)).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(bookingEntries(pageOff)).isZero();
        mvc.perform(get(pageUrl).session(owner)).andExpect(content().string(containsString("flow.side.guest@example.com")));

        // 勾回「預約頁」,改取消勾選「行事曆」:換成行事曆上的活動消失、預約的活動還在。
        mvc.perform(post("/booking/" + pageId + "/visible").session(owner).with(csrf()).param("visible", "true")
                        .param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/calendars/" + calendarId + "/visible").session(owner).with(csrf())
                        .param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(status().is3xxRedirection());
        String calendarOff = body(mvc, get(dayUrl).session(owner).param("view", "day").param("date", TOMORROW.toString()));
        org.assertj.core.api.Assertions.assertThat(calendarEntries(calendarOff)).isZero();
        org.assertj.core.api.Assertions.assertThat(bookingEntries(calendarOff)).isEqualTo(1);

        // 只影響自己的畫面;不能管理這個預約頁的人送出請求一律 404。
        mvc.perform(post("/booking/" + pageId + "/visible").session(stranger).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void sidebarColorOfABookingPageIsPerUserValidatedAndResettable() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.color.owner@example.com", "色彩主人");
        MockHttpSession stranger = signUpAndLogin("flow.color.stranger@example.com", "色彩路人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        String pageUrl = mvc.perform(createPage(owner, calendarId, "換色預約頁"))
                .andExpect(redirectedUrlPattern("/booking/*")).andReturn().getResponse().getRedirectedUrl();
        String pageId = pageUrl.substring(pageUrl.lastIndexOf('/') + 1);

        // 預設是紫色,色塊是可以選顏色的 <input type=color>。
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/").session(owner)))
                .contains("/booking/" + pageId + "/color").contains("value=\"#8b5cf6\"");

        mvc.perform(post("/booking/" + pageId + "/color").session(owner).with(csrf())
                        .param("color", "#E11D48").param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(redirectedUrl("/?view=day&date=" + TOMORROW));
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/").session(owner))).contains("value=\"#e11d48\"");

        // 不合法的值不會存(也不能塞進 style);空白還原預設;不能管理的人 404。
        mvc.perform(post("/booking/" + pageId + "/color").session(owner).with(csrf())
                .param("color", "red;background:url(x)")).andExpect(status().is3xxRedirection());
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/").session(owner)))
                .contains("value=\"#e11d48\"").doesNotContain("url(x)");
        mvc.perform(post("/booking/" + pageId + "/color").session(stranger).with(csrf()).param("color", "#000000"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/booking/" + pageId + "/color").session(owner).with(csrf()).param("color", ""))
                .andExpect(status().is3xxRedirection());
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/").session(owner))).contains("value=\"#8b5cf6\"");
    }

    @Test
    void disabledOrDeletedPagesStopWorkingAndOthersCannotEditThem() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.book2.owner@example.com", "主人二");
        MockHttpSession other = signUpAndLogin("flow.book2.other@example.com", "別人二");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        String pageUrl = mvc.perform(createPage(owner, calendarId, "會被停用"))
                .andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");

        // 預約頁清單每一列都有「編輯」與「刪除」。
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/booking").session(owner)))
                .contains("href=\"" + pageUrl + "\"").contains("action=\"" + pageUrl + "/delete\"")
                .contains(">編輯<").doesNotContain("不需要帳號");

        mvc.perform(get(pageUrl).session(other)).andExpect(status().isNotFound());
        mvc.perform(post(pageUrl + "/delete").session(other).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/book/" + slug).session(other)).andExpect(status().isOk());

        // 取消勾選「開放預約」並儲存。
        MockHttpServletRequestBuilder disable = post(pageUrl).session(owner).with(csrf())
                .param("calendarId", calendarId).param("title", "會被停用")
                // 瀏覽器會為每個勾選框附上 _欄位名 標記;沒勾選時只剩標記,Spring 才知道要設成 false。
                .param("_enabled", "on")
                .param("noticeHours", "0").param("daysAhead", "30").param("mode", "WEEKLY");
        everyDayThreePoints(disable);        mvc.perform(disable).andExpect(redirectedUrl(pageUrl + "?saved"));
        mvc.perform(get("/book/" + slug).session(other)).andExpect(status().isNotFound());

        mvc.perform(post(pageUrl + "/delete").session(owner).with(csrf())).andExpect(redirectedUrl("/booking"));
        mvc.perform(get(pageUrl).session(owner)).andExpect(status().isNotFound());
    }

    @Test
    void creatorAddsCoEditorWhoCanEditButNotManageEditors() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.roles.owner@example.com", "建立者甲");
        MockHttpSession editor = signUpAndLogin("flow.roles.editor@example.com", "編輯者乙");
        MockHttpSession regular = signUpAndLogin("flow.roles.user@example.com", "一般丙");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        String pageUrl = mvc.perform(createPage(owner, calendarId, "共用的預約頁"))
                .andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");

        mvc.perform(get(pageUrl).session(editor)).andExpect(status().isNotFound());

        mvc.perform(post(pageUrl + "/editors").session(owner).with(csrf()).param("email", "nobody.roles@example.com"))
                .andExpect(redirectedUrl(pageUrl + "#editors"))
                .andExpect(flash().attribute("editorError", containsString("找不到")));
        mvc.perform(post(pageUrl + "/editors").session(owner).with(csrf()).param("email", "flow.roles.editor@example.com"))
                .andExpect(redirectedUrl(pageUrl + "#editors"));
        org.assertj.core.api.Assertions.assertThat(body(mvc, get(pageUrl).session(owner)))
                .contains("編輯者乙").contains("/editors/").contains("加入");

        // 共用編輯者:清單看得到、標示建立者;設定頁沒有「加入」與行事曆選單。
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/booking").session(editor)))
                .contains("共用的預約頁").contains("建立者 建立者甲");
        String editorView = body(mvc, get(pageUrl).session(editor));
        org.assertj.core.api.Assertions.assertThat(editorView)
                .contains("你是這個預約頁的共用編輯者").contains("只有建立者可以更換")
                .doesNotContain("用 Email 加入共用編輯者").doesNotContain("<select id=\"calendarId\"");
        org.assertj.core.api.Assertions.assertThat(editorView).doesNotContain("/remove\"").contains("/editors/leave");

        MockHttpServletRequestBuilder rename = post(pageUrl).session(editor).with(csrf())
                .param("calendarId", calendarId).param("title", "編輯者改了標題")
                .param("noticeHours", "0").param("daysAhead", "30").param("mode", "WEEKLY").param("enabled", "true");
        everyDayThreePoints(rename);
        mvc.perform(rename).andExpect(redirectedUrl(pageUrl + "?saved"));
        mvc.perform(post(pageUrl + "/editors").session(editor).with(csrf()).param("email", "flow.roles.user@example.com"))
                .andExpect(status().isNotFound());

        // 一般使用者只能預約;編輯者看得到這筆預約。
        mvc.perform(get(pageUrl).session(regular)).andExpect(status().isNotFound());
        String bookedUrl = mvc.perform(post("/book/" + slug).session(regular).with(csrf()).param("start", TOMORROW + "T09:00"))
                .andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(bookedUrl).session(editor)).andExpect(status().isOk());
        org.assertj.core.api.Assertions.assertThat(body(mvc, get(pageUrl).session(editor))).contains("一般丙");

        // 「讓所有帳號都成為共用編輯者」:只有建立者能切換,打開後一般使用者也能管理。
        org.assertj.core.api.Assertions.assertThat(body(mvc, get(pageUrl).session(owner))).contains("讓所有帳號都成為共用編輯者");
        mvc.perform(post(pageUrl + "/editors/all").session(editor).with(csrf()).param("enabled", "true"))
                .andExpect(status().isNotFound());
        mvc.perform(post(pageUrl + "/editors/all").session(owner).with(csrf()).param("enabled", "true"))
                .andExpect(redirectedUrl(pageUrl + "#editors"));
        org.assertj.core.api.Assertions.assertThat(body(mvc, get(pageUrl).session(regular)))
                .contains("所有帳號(包含之後新增的帳號)都是這個預約頁的共用編輯者");
        mvc.perform(post(pageUrl + "/editors/all").session(owner).with(csrf()).param("enabled", "false"));
        mvc.perform(get(pageUrl).session(regular)).andExpect(status().isNotFound());

        // 編輯者可以刪除整個預約頁。
        mvc.perform(post(pageUrl + "/delete").session(editor).with(csrf())).andExpect(redirectedUrl("/booking"));
        mvc.perform(get(pageUrl).session(owner)).andExpect(status().isNotFound());
    }

    @Test
    void badPageSettingsShowAnError() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.book3.owner@example.com", "主人三");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");

        mvc.perform(post("/booking").session(owner).with(csrf())
                        .param("calendarId", calendarId).param("title", "沒選星期")
                        .param("noticeHours", "0").param("daysAhead", "30"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("請至少開放一個預約點")));
    }

    @Test
    void ownerSetsHowManyTimesEachAccountCanBook() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.limit.owner@example.com", "上限主人");
        MockHttpSession guest = signUpAndLogin("flow.limit.guest@example.com", "上限客人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/booking/new").session(owner)))
                .contains("每個帳號最多預約幾個時段").doesNotContain("需要幾個預約點");

        String pageUrl = mvc.perform(createPage(owner, calendarId, "可約兩次").param("perUserLimit", "2"))
                .andExpect(redirectedUrlPattern("/booking/*")).andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");
        org.assertj.core.api.Assertions.assertThat(body(mvc, get(pageUrl).session(owner)))
                .containsPattern("name=\"perUserLimit\"[^>]*value=\"2\"");

        // 預約頁不再有「需要幾個預約點」。
        mvc.perform(get("/book/" + slug).session(guest))
                .andExpect(content().string(not(containsString("需要幾個預約點"))))
                .andExpect(content().string(containsString("每個帳號最多預約 2 個時段")));

        mvc.perform(post("/book/" + slug).session(guest).with(csrf()).param("start", TOMORROW + "T09:00"))
                .andExpect(redirectedUrlPattern("/booked/*"));
        mvc.perform(post("/book/" + slug).session(guest).with(csrf()).param("start", TOMORROW + "T10:00"))
                .andExpect(redirectedUrlPattern("/booked/*"));
        mvc.perform(post("/book/" + slug).session(guest).with(csrf()).param("start", TOMORROW + "T11:00"))
                .andExpect(redirectedUrl("/book/" + slug));
        mvc.perform(get("/book/" + slug).session(guest))
                .andExpect(content().string(containsString("你的預約(2 / 2)")));

        // 上限超出 1–10:表單顯示錯誤。
        mvc.perform(createPage(owner, calendarId, "上限太大").param("perUserLimit", "11"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("每個帳號最多預約數需在 1 到 10 之間")));
    }

    @Test
    void weekdayCheckboxAndQuantityDecideTheBookingPointsAndTimesAreFree() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.points.owner@example.com", "預約點主人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        LocalDate monday = TOMORROW.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY));

        // 新增表單:每個星期有數量下拉選單、每個預約點有開始與結束;兩種開放方式都在;星期旁邊有預計日期。
        String form = body(mvc, get("/booking/new").session(owner));
        org.assertj.core.api.Assertions.assertThat(form)
                .contains("class=\"day-count\"").contains("數量").contains("每週固定").contains("指定日期")
                .contains("日期 ").contains("新增日期").contains("data-dow=\"1\"").contains("dates-toggle").contains("data-full=\"");

        // 只勾週一,四個預約點,開始與結束都自由設定、長度各不相同;週二沒勾,送了資料也要忽略。
        MockHttpServletRequestBuilder create = post("/booking").session(owner).with(csrf())
                .param("calendarId", calendarId).param("title", "週一四個點")
                .param("noticeHours", "0").param("daysAhead", "30").param("mode", "WEEKLY").param("enabled", "true")
                .param("days[0].enabled", "true").param("days[0].count", "4")
                .param("days[0].ranges[0].start", "09:00").param("days[0].ranges[0].end", "10:00")
                .param("days[0].ranges[1].start", "10:00").param("days[0].ranges[1].end", "10:45")
                .param("days[0].ranges[2].start", "13:00").param("days[0].ranges[2].end", "13:30")
                .param("days[0].ranges[3].start", "15:00").param("days[0].ranges[3].end", "16:45")
                .param("_days[1].enabled", "on").param("days[1].count", "5")
                .param("days[1].ranges[0].start", "09:00").param("days[1].ranges[0].end", "10:00");
        String pageUrl = mvc.perform(create).andExpect(redirectedUrlPattern("/booking/*"))
                .andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");

        String publicPage = body(mvc, get("/book/" + slug).param("from", monday.toString()).session(owner));
        org.assertj.core.api.Assertions.assertThat(publicPage)
                .contains("T09:00").contains("T10:00").contains("T13:00").contains("T15:00")
                .contains("15:00–16:45") // 自由設定的結束時間原樣顯示
                .doesNotContain("T11:00").doesNotContain("T14:00")
                .doesNotContain(monday.plusDays(1).toString() + "T"); // 週二沒開放
        mvc.perform(get("/book/" + slug + "/confirm").param("start", monday + "T13:00").session(owner))
                .andExpect(content().string(containsString("13:00 – 13:30")));

        // 編輯頁還原成「勾選 + 數量 4」。
        String edit = body(mvc, get(pageUrl).session(owner));
        org.assertj.core.api.Assertions.assertThat(edit).containsPattern("<option value=\"4\" selected");
    }

    @Test
    void overlappingPointsAreRejectedWithAMessage() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.overlap.owner@example.com", "重疊主人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");

        mvc.perform(post("/booking").session(owner).with(csrf())
                        .param("calendarId", calendarId).param("title", "重疊")
                        .param("noticeHours", "0").param("daysAhead", "30").param("mode", "WEEKLY")
                        .param("days[0].enabled", "true").param("days[0].count", "2")
                        .param("days[0].ranges[0].start", "09:00").param("days[0].ranges[0].end", "11:00")
                        .param("days[0].ranges[1].start", "10:00").param("days[0].ranges[1].end", "12:00"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("同一天的預約點時間不能重疊")));
    }

    @Test
    void datesModeShowsPickedDatesAndOnlyThoseDatesAreBookable() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.dates.owner@example.com", "日期主人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        LocalDate picked = TOMORROW.plusDays(2);

        // 指定日期模式:挑一個日期、兩個預約點。每週那邊也送了資料(會保留但不生效)。
        MockHttpServletRequestBuilder create = post("/booking").session(owner).with(csrf())
                .param("calendarId", calendarId).param("title", "指定日期").param("noticeHours", "0")
                .param("daysAhead", "30").param("mode", "DATES").param("enabled", "true")
                .param("dateDays[0].date", picked.toString()).param("dateDays[0].count", "2")
                .param("dateDays[0].ranges[0].start", "14:00").param("dateDays[0].ranges[0].end", "14:30")
                .param("dateDays[0].ranges[1].start", "16:00").param("dateDays[0].ranges[1].end", "17:00")
                .param("dateDays[1].count", "1"); // 沒選日期的區塊直接略過
        everyDayThreePoints(create);
        String pageUrl = mvc.perform(create).andExpect(redirectedUrlPattern("/booking/*"))
                .andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");

        // 編輯頁把日期顯示出來,並停在「指定日期」模式。
        String edit = body(mvc, get(pageUrl).session(owner));
        org.assertj.core.api.Assertions.assertThat(edit)
                .contains("value=\"" + picked + "\"")
                .containsPattern("value=\"DATES\"[^>]*checked");

        // 公開頁只有那一天,而且標題顯示完整日期(含年份與星期)。
        String publicPage = body(mvc, get("/book/" + slug).param("from", TOMORROW.toString()).session(owner));
        org.assertj.core.api.Assertions.assertThat(publicPage)
                .contains(picked + "T14:00").contains(picked + "T16:00")
                .contains(picked.getYear() + " 年 " + picked.getMonthValue() + " 月 " + picked.getDayOfMonth() + " 日")
                .doesNotContain(TOMORROW + "T09:00") // 每週模式的預約點不生效
                .doesNotContain(TOMORROW.plusDays(1) + "T");
        MockHttpSession guest = signUpAndLogin("flow.dates.guest@example.com", "小日");
        mvc.perform(post("/book/" + slug).session(guest).with(csrf()).param("start", picked + "T16:00"))
                .andExpect(redirectedUrlPattern("/booked/*"));

        // 切回每週模式:每週設定還在。
        MockHttpServletRequestBuilder back = post(pageUrl).session(owner).with(csrf())
                .param("calendarId", calendarId).param("title", "指定日期").param("noticeHours", "0")
                .param("daysAhead", "30").param("mode", "WEEKLY").param("enabled", "true")
                .param("dateDays[0].date", picked.toString()).param("dateDays[0].count", "2")
                .param("dateDays[0].ranges[0].start", "14:00").param("dateDays[0].ranges[0].end", "14:30")
                .param("dateDays[0].ranges[1].start", "16:00").param("dateDays[0].ranges[1].end", "17:00");
        everyDayThreePoints(back);
        mvc.perform(back).andExpect(redirectedUrl(pageUrl + "?saved"));
        mvc.perform(get("/book/" + slug).param("from", TOMORROW.toString()).session(owner))
                .andExpect(content().string(containsString(TOMORROW + "T09:00")));
    }

    @Test
    void datesModeWithoutAnyDateShowsAnError() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.nodate.owner@example.com", "沒日期主人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");

        mvc.perform(post("/booking").session(owner).with(csrf())
                        .param("calendarId", calendarId).param("title", "沒挑日期")
                        .param("noticeHours", "0").param("daysAhead", "30").param("mode", "DATES"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("請至少選一個日期並開放一個預約點")));
    }

    /**
     * 「新增日期」的範本由網頁上的 JavaScript 複製,欄位名稱裡的佔位字一定要原封不動留到瀏覽器。
     * 曾經因為佔位字寫成 __IDX__,被 Thymeleaf 當成預先處理語法吃掉(變成 [IDX]),
     * 真實瀏覽器新增日期後送出就會 500。MockMvc 不執行 JavaScript,只能靠檢查輸出的 HTML 來防止再發生。
     */
    @Test
    void theNewDateTemplateKeepsItsPlaceholderIntact() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.template.owner@example.com", "範本主人");

        String html = body(mvc, get("/booking/new").session(owner));

        org.assertj.core.api.Assertions.assertThat(html).doesNotContain("dateDays[IDX]");
        // 日期、數量各 1 個欄位,加上 12 個預約點各自的開始與結束 = 26 個欄位名稱都要帶著佔位字。
        long placeholders = java.util.regex.Pattern.compile("name=\"dateDays\\[@@IDX@@\\]\\.").matcher(html).results().count();
        org.assertj.core.api.Assertions.assertThat(placeholders).isEqualTo(2 + 12 * 2);
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("name=\"dateDays[@@IDX@@].ranges[0].start\"")
                .contains("name=\"dateDays[@@IDX@@].ranges[11].end\"")
                .contains(".replace(/@@IDX@@/g");
    }

    @Test
    void datePagerOnlyAppearsWhenThereAreMoreDaysAndJumpsToThem() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.pager.owner@example.com", "分頁主人");
        MockHttpSession guest = signUpAndLogin("flow.pager.guest@example.com", "分頁客人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Taipei"));

        // 開放 30 天、每天都有時段:第一頁只有「更晚」,中間頁兩邊都有,最後一頁只有「更早」。
        String longUrl = mvc.perform(createPage(owner, calendarId, "長期")).andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(longUrl).session(owner)), "/book/([a-z0-9]{10})");
        // 預約頁的網址旁邊有複製按鈕(清單與設定頁都有)
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/booking").session(owner)))
                .contains("data-copy=\"http").contains("/book/" + slug).contains("/js/copy.js");
        org.assertj.core.api.Assertions.assertThat(body(mvc, get(longUrl).session(owner)))
                .contains("class=\"copy-button\"").contains("/js/copy.js");
        String first = body(mvc, get("/book/" + slug).session(guest));
        org.assertj.core.api.Assertions.assertThat(first).contains("class=\"pager\"")
                .contains("from=" + today.plusDays(14)).doesNotContain("rel=\"prev\"").doesNotContain("較早").doesNotContain("較晚");
        String middle = body(mvc, get("/book/" + slug).param("from", today.plusDays(14).toString()).session(guest));
        org.assertj.core.api.Assertions.assertThat(middle).contains("rel=\"prev\"").contains("rel=\"next\"")
                .contains("from=" + today.plusDays(28));
        String last = body(mvc, get("/book/" + slug).param("from", today.plusDays(28).toString()).session(guest));
        org.assertj.core.api.Assertions.assertThat(last).contains("rel=\"prev\"").doesNotContain("rel=\"next\"");

        // 只開放 7 天:一頁就看完,沒有更多資訊就完全不顯示翻頁。
        MockHttpServletRequestBuilder shortPage = post("/booking").session(owner).with(csrf())
                .param("calendarId", calendarId).param("title", "短期").param("description", "")
                .param("noticeHours", "0").param("daysAhead", "7")
                .param("mode", "WEEKLY").param("enabled", "true");
        String shortUrl = mvc.perform(everyDayThreePoints(shortPage)).andReturn().getResponse().getRedirectedUrl();
        String shortSlug = find(body(mvc, get(shortUrl).session(owner)), "/book/([a-z0-9]{10})");
        org.assertj.core.api.Assertions.assertThat(body(mvc, get("/book/" + shortSlug).session(guest)))
                .contains("短期").doesNotContain("class=\"pager\"");
    }
}
