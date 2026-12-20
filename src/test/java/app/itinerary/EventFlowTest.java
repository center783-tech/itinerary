package app.itinerary;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import app.itinerary.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EventFlowTest {

    private static final String DAY = LocalDate.now(ZoneId.of("Asia/Taipei")).plusDays(30).toString();
    private static final String FAR_DAY = LocalDate.now(ZoneId.of("Asia/Taipei")).plusDays(100).toString();

    @Autowired MockMvc mvc;
    @Autowired UserService accountService;

    private MockHttpSession signUpAndLogin(String email) throws Exception {
        TestAccounts.create(accountService, email, "測試者");
        MvcResult login = mvc.perform(post("/login").with(csrf())
                .param("email", email).param("password", "correct-horse")).andReturn();
        return (MockHttpSession) login.getRequest().getSession(false);
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder createEvent(
            MockHttpSession session, String calendarId, String title) {
        return post("/events").session(session).with(csrf())
                .param("calendarId", calendarId)
                .param("title", title)
                .param("startDate", DAY).param("startTime", "09:00")
                .param("endDate", DAY).param("endTime", "10:30")
                .param("freq", "NONE").param("interval", "1");
    }

    /** The personal calendar id is the first option of the new-event form. */
    private String firstCalendarId(MockHttpSession session) throws Exception {
        String html = mvc.perform(get("/events/new").session(session).param("date", DAY))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<option value=\"(\\d+)\"").matcher(html);
        if (!m.find()) {
            throw new AssertionError("no calendar option in form");
        }
        return m.group(1);
    }

    @Test
    void homePageHasTheMobileDrawerAndAddButton() throws Exception {
        MockHttpSession session = signUpAndLogin("flow.mobile@example.com");
        String html = mvc.perform(get("/").session(session).param("view", "week").param("date", DAY))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("/css/home-mobile.css")
                .contains("id=\"drawer-toggle\"").contains("id=\"drawer\"")
                // 抽屜裡的檢視切換標出目前的檢視,也有其他頁面的連結與登出
                .containsPattern("<a [^>]*view=week[^>]*class=\"active\">\\s*<svg")
                .contains("管理行事曆").contains(">設定</a>").contains("登出(測試者)")
                // 右下角的新增按鈕會開活動視窗(連到 /events/new)
                .containsPattern("class=\"fab\" href=\"/events/new\\?date=" + DAY + "\"");
        // 樣式檔不需要登入就拿得到(登入頁之前的快取、Service Worker)
        mvc.perform(get("/css/home-mobile.css")).andExpect(status().isOk());
    }

    @Test
    void eventsRequireLogin() throws Exception {
        mvc.perform(get("/events/new")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void createdEventShowsInMonthWeekAndDayViews() throws Exception {
        MockHttpSession session = signUpAndLogin("flow.views@example.com");

        mvc.perform(createEvent(session, firstCalendarId(session), "牙醫回診"))
                .andExpect(redirectedUrl("/?view=month&date=" + DAY));

        for (String view : new String[] {"month", "week", "day"}) {
            mvc.perform(get("/").session(session).param("view", view).param("date", DAY))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("牙醫回診")));
        }
        mvc.perform(get("/").session(session).param("view", "month").param("date", FAR_DAY))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("牙醫回診"))));
    }

    @Test
    void invalidEventShowsErrorsInsteadOfSaving() throws Exception {
        MockHttpSession session = signUpAndLogin("flow.invalid@example.com");
        String calendarId = firstCalendarId(session);

        mvc.perform(post("/events").session(session).with(csrf())
                        .param("calendarId", calendarId).param("title", "")
                        .param("startDate", DAY).param("endDate", DAY))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("請輸入標題")));

        mvc.perform(post("/events").session(session).with(csrf())
                        .param("calendarId", calendarId).param("title", "倒著的時間")
                        .param("startDate", DAY).param("startTime", "10:00")
                        .param("endDate", DAY).param("endTime", "09:00"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("結束時間必須晚於開始時間")));
    }

    @Test
    void dialogRequestsGetOnlyTheFormFragmentAndErrorsStayInTheDialog() throws Exception {
        MockHttpSession session = signUpAndLogin("flow.dialog@example.com");
        String calendarId = firstCalendarId(session);

        // 日曆頁的彈出視窗帶 X-Dialog 標頭:只回表單片段(沒有整頁版面),一般請求仍是整頁。
        String fragment = mvc.perform(get("/events/new").param("date", DAY).session(session).header("X-Dialog", "1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(fragment).contains("新增活動").contains("name=\"title\"")
                .doesNotContain("<html").doesNotContain("<script");
        mvc.perform(get("/events/new").param("date", DAY).session(session))
                .andExpect(content().string(containsString("<html")));

        // 驗證失敗:不轉址,回傳帶錯誤訊息的片段,視窗原地顯示。
        mvc.perform(post("/events").session(session).with(csrf()).header("X-Dialog", "1")
                        .param("calendarId", calendarId).param("title", "")
                        .param("startDate", DAY).param("endDate", DAY))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("請輸入標題")))
                .andExpect(content().string(not(containsString("<html"))));
        // 成功:照舊轉址(瀏覽器端據此重新整理日曆)。
        mvc.perform(post("/events").session(session).with(csrf()).header("X-Dialog", "1")
                        .param("calendarId", calendarId).param("title", "視窗新增").param("startDate", DAY)
                        .param("endDate", DAY).param("startTime", "09:00").param("endTime", "10:00")
                        .param("freq", "NONE").param("interval", "1"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void newEventFormCarriesTheMinimumDateAndTimeButEditDoesNot() throws Exception {
        MockHttpSession session = signUpAndLogin("flow.mintime@example.com");
        String calendarId = firstCalendarId(session);
        // 新增:給前端 JS 今天與現在(到分鐘)當下限,並載入限制用的 event-form.js;驗證失敗重新顯示也一樣。
        String fresh = mvc.perform(get("/events/new").param("date", DAY).session(session))
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(fresh).containsPattern("data-min-date=\"\\d{4}-\\d{2}-\\d{2}\"")
                .containsPattern("data-min-time=\"\\d{2}:\\d{2}\"").contains("/js/event-form.js");
        String failed = mvc.perform(post("/events").session(session).with(csrf()).param("calendarId", calendarId)
                        .param("title", "").param("startDate", DAY).param("endDate", DAY))
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(failed).containsPattern("data-min-time=\"\\d{2}:\\d{2}\"");
    }

    @Test
    void editAndDeleteFromTheEventPage() throws Exception {
        MockHttpSession session = signUpAndLogin("flow.edit@example.com");
        mvc.perform(createEvent(session, firstCalendarId(session), "原標題"));
        String month = mvc.perform(get("/").session(session).param("date", DAY))
                .andReturn().getResponse().getContentAsString();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("/events/(\\d+)\"").matcher(month);
        if (!m.find()) {
            throw new AssertionError("event link not found");
        }
        String id = m.group(1);

        mvc.perform(get("/events/" + id).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("原標題")));

        mvc.perform(post("/events/" + id).session(session).with(csrf())
                        .param("calendarId", firstCalendarId(session)).param("title", "新標題")
                        .param("startDate", DAY).param("startTime", "09:00")
                        .param("endDate", DAY).param("endTime", "10:30").param("freq", "NONE").param("interval", "1"))
                .andExpect(redirectedUrl("/?view=month&date=" + DAY));
        mvc.perform(get("/").session(session).param("date", DAY))
                .andExpect(content().string(containsString("新標題")));

        mvc.perform(post("/events/" + id + "/delete").session(session).with(csrf()).param("date", DAY))
                .andExpect(redirectedUrl("/?view=month&date=" + DAY));
        mvc.perform(get("/events/" + id).session(session)).andExpect(status().isNotFound());
    }

    @Test
    void anotherUserCannotOpenTheEvent() throws Exception {
        MockHttpSession owner = signUpAndLogin("flow.owner@example.com");
        mvc.perform(createEvent(owner, firstCalendarId(owner), "私人行程"));
        String html = mvc.perform(get("/").session(owner).param("date", DAY))
                .andReturn().getResponse().getContentAsString();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("/events/(\\d+)\"").matcher(html);
        if (!m.find()) {
            throw new AssertionError("event link not found");
        }

        MockHttpSession other = signUpAndLogin("flow.other@example.com");
        mvc.perform(get("/events/" + m.group(1)).session(other)).andExpect(status().isNotFound());
        mvc.perform(post("/events/" + m.group(1) + "/delete").session(other).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void pastEventIsRejectedAndPastDayOpensTheFormOnToday() throws Exception {
        MockHttpSession session = signUpAndLogin("flow.past@example.com");
        String calendarId = firstCalendarId(session);
        String yesterday = LocalDate.now(ZoneId.of("Asia/Taipei")).minusDays(1).toString();
        String today = LocalDate.now(ZoneId.of("Asia/Taipei")).toString();

        mvc.perform(post("/events").session(session).with(csrf())
                        .param("calendarId", calendarId).param("title", "昨天的事")
                        .param("startDate", yesterday).param("startTime", "09:00")
                        .param("endDate", yesterday).param("endTime", "10:00").param("freq", "NONE").param("interval", "1"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("不能在過去的時間新增活動")));

        mvc.perform(get("/events/new").session(session).param("date", yesterday))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"" + today + "\"")))
                .andExpect(content().string(containsString("min=\"" + today + "\"")));
    }
}