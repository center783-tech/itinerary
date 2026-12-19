package app.itinerary;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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

    private MockHttpSession signUpAndLogin(String email, String name) throws Exception {
        mvc.perform(post("/register").with(csrf())
                .param("displayName", name).param("email", email).param("password", "correct-horse"));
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
    void managementPagesNeedLoginButPublicBookingDoesNot() throws Exception {
        mvc.perform(get("/booking")).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/calendars")).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/book/does-not-exist")).andExpect(status().isNotFound());
        mvc.perform(get("/booked/does-not-exist")).andExpect(status().isNotFound());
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
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");

        String pageUrl = mvc.perform(createPage(owner, calendarId, "三十分鐘聊聊"))
                .andExpect(redirectedUrlPattern("/booking/*")).andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");

        // 沒登入的人看得到預約頁與時段。
        String publicPage = body(mvc, get("/book/" + slug));
        org.assertj.core.api.Assertions.assertThat(publicPage).contains("三十分鐘聊聊").contains("歡迎預約");
        String startParam = TOMORROW + "T09:00";
        mvc.perform(get("/book/" + slug + "/confirm").param("start", startParam))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("確認預約")));

        // 機器人填了陷阱欄位:不會建立預約。
        mvc.perform(post("/book/" + slug).with(csrf()).param("start", startParam).param("name", "機器人")
                        .param("email", "bot@example.com").param("website", "http://spam.example"))
                .andExpect(redirectedUrl("/book/" + slug));
        mvc.perform(get("/").session(owner).param("date", TOMORROW.toString()))
                .andExpect(content().string(not(containsString("預約:機器人"))));

        // Email 格式錯誤:回到確認頁,時段仍保留。
        mvc.perform(post("/book/" + slug).with(csrf()).param("start", startParam).param("name", "小華")
                        .param("email", "壞的"))
                .andExpect(redirectedUrl("/book/" + slug + "/confirm?start=" + startParam + "&count=1"));

        // 正確預約。
        String bookedUrl = mvc.perform(post("/book/" + slug).with(csrf()).param("start", startParam)
                        .param("name", "小華").param("email", "hua@example.com").param("note", "想請教"))
                .andExpect(redirectedUrlPattern("/booked/*")).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(bookedUrl)).andExpect(content().string(containsString("預約完成")))
                .andExpect(content().string(containsString("hua@example.com")));

        // 主人的日曆上出現這筆預約,主人的管理頁列出它。
        mvc.perform(get("/").session(owner).param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(content().string(containsString("預約:小華")));
        mvc.perform(get(pageUrl).session(owner)).andExpect(content().string(containsString("hua@example.com")));

        // 同一時段第二個人預約:被擋下並回到預約頁。
        mvc.perform(post("/book/" + slug).with(csrf()).param("start", startParam).param("name", "晚到")
                        .param("email", "late@example.com"))
                .andExpect(redirectedUrl("/book/" + slug));

        // 預約者取消:時段釋出,活動消失,取消連結失效。
        mvc.perform(post(bookedUrl + "/cancel").with(csrf()))
                .andExpect(status().isOk()).andExpect(content().string(containsString("預約已取消")));
        mvc.perform(get(bookedUrl)).andExpect(status().isNotFound());
        mvc.perform(get("/").session(owner).param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(content().string(not(containsString("預約:小華"))));
        mvc.perform(get("/book/" + slug + "/confirm").param("start", startParam)).andExpect(status().isOk());
    }

    @Test
    void disabledOrDeletedPagesStopWorkingAndOthersCannotEditThem() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.book2.owner@example.com", "主人二");
        MockHttpSession other = signUpAndLogin("flow.book2.other@example.com", "別人二");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        String pageUrl = mvc.perform(createPage(owner, calendarId, "會被停用"))
                .andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");

        mvc.perform(get(pageUrl).session(other)).andExpect(status().isNotFound());
        mvc.perform(post(pageUrl + "/delete").session(other).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/book/" + slug)).andExpect(status().isOk());

        // 取消勾選「開放預約」並儲存。
        MockHttpServletRequestBuilder disable = post(pageUrl).session(owner).with(csrf())
                .param("calendarId", calendarId).param("title", "會被停用")
                // 瀏覽器會為每個勾選框附上 _欄位名 標記;沒勾選時只剩標記,Spring 才知道要設成 false。
                .param("_enabled", "on")
                .param("noticeHours", "0").param("daysAhead", "30").param("mode", "WEEKLY");
        everyDayThreePoints(disable);        mvc.perform(disable).andExpect(redirectedUrl(pageUrl + "?saved"));
        mvc.perform(get("/book/" + slug)).andExpect(status().isNotFound());

        mvc.perform(post(pageUrl + "/delete").session(owner).with(csrf())).andExpect(redirectedUrl("/booking"));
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
    void bookingSeveralSlotsAtOnce() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.multi.owner@example.com", "多時段主人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        String pageUrl = mvc.perform(createPage(owner, calendarId, "長時間諮詢"))
                .andReturn().getResponse().getRedirectedUrl();
        String slug = find(body(mvc, get(pageUrl).session(owner)), "/book/([a-z0-9]{10})");
        String start = TOMORROW + "T09:00";

        // 預約頁旁邊有「需要幾個時段」下拉選單;選 3 個時,預約點會顯示成 09:00–12:00。
        mvc.perform(get("/book/" + slug)).andExpect(content().string(containsString("需要幾個預約點")));
        mvc.perform(get("/book/" + slug).param("count", "3"))
                .andExpect(content().string(containsString("09:00–12:00")))
                .andExpect(content().string(containsString("count=3")));
        // 網址被亂改成超過上限時不會出錯,而是夾回上限。
        mvc.perform(get("/book/" + slug).param("count", "99")).andExpect(status().isOk());

        mvc.perform(get("/book/" + slug + "/confirm").param("start", start).param("count", "3"))
                .andExpect(content().string(containsString("共 3 個預約點")));

        String bookedUrl = mvc.perform(post("/book/" + slug).with(csrf()).param("start", start).param("count", "3")
                        .param("name", "小長").param("email", "long@example.com"))
                .andExpect(redirectedUrlPattern("/booked/*")).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(bookedUrl)).andExpect(content().string(containsString("共 3 個預約點")))
                .andExpect(content().string(containsString("09:00 – 12:00")));
        mvc.perform(get("/").session(owner).param("view", "day").param("date", TOMORROW.toString()))
                .andExpect(content().string(containsString("預約:小長")));

        // 被占走的中間時段不能再預約,也不能再選到涵蓋它的連續時段。
        mvc.perform(get("/book/" + slug + "/confirm").param("start", TOMORROW + "T10:00"))
                .andExpect(redirectedUrl("/book/" + slug));
        mvc.perform(get("/book/" + slug + "/confirm").param("start", TOMORROW + "T08:00").param("count", "2"))
                .andExpect(redirectedUrl("/book/" + slug));
        // 超過主人設定的上限:被擋下。
        mvc.perform(get("/book/" + slug + "/confirm").param("start", TOMORROW + "T13:00").param("count", "9"))
                .andExpect(redirectedUrl("/book/" + slug));
    }

    @Test
    void weekdayCheckboxAndQuantityDecideTheBookingPointsAndTimesAreFree() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.points.owner@example.com", "預約點主人");
        String calendarId = find(body(mvc, get("/booking/new").session(owner)), "<option value=\"(\\d+)\"");
        LocalDate monday = TOMORROW.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY));

        // 新增表單:每個星期有數量下拉選單、每個預約點有開始與結束;兩種開放方式都在;星期旁邊有下次日期。
        String form = body(mvc, get("/booking/new").session(owner));
        org.assertj.core.api.Assertions.assertThat(form)
                .contains("class=\"day-count\"").contains("數量").contains("每週固定").contains("指定日期")
                .contains("下次 ").contains("新增日期").contains("data-dow=\"1\"").contains("dates-toggle").contains("data-full=\"");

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

        String publicPage = body(mvc, get("/book/" + slug).param("from", monday.toString()));
        org.assertj.core.api.Assertions.assertThat(publicPage)
                .contains("T09:00").contains("T10:00").contains("T13:00").contains("T15:00")
                .contains("15:00–16:45") // 自由設定的結束時間原樣顯示
                .doesNotContain("T11:00").doesNotContain("T14:00")
                .doesNotContain(monday.plusDays(1).toString() + "T"); // 週二沒開放
        mvc.perform(get("/book/" + slug + "/confirm").param("start", monday + "T13:00"))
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
        String publicPage = body(mvc, get("/book/" + slug).param("from", TOMORROW.toString()));
        org.assertj.core.api.Assertions.assertThat(publicPage)
                .contains(picked + "T14:00").contains(picked + "T16:00")
                .contains(picked.getYear() + " 年 " + picked.getMonthValue() + " 月 " + picked.getDayOfMonth() + " 日")
                .doesNotContain(TOMORROW + "T09:00") // 每週模式的預約點不生效
                .doesNotContain(TOMORROW.plusDays(1) + "T");
        mvc.perform(post("/book/" + slug).with(csrf()).param("start", picked + "T16:00")
                        .param("name", "小日").param("email", "day@example.com"))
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
        mvc.perform(get("/book/" + slug).param("from", TOMORROW.toString()))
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
}