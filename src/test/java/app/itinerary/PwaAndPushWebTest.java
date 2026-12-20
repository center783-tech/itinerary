package app.itinerary;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import app.itinerary.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PushTestConfig.class)
class PwaAndPushWebTest {

    @Autowired MockMvc mvc;
    @Autowired UserService accountService;
    @Autowired RecordingPushSender sender;

    @BeforeEach
    void clear() {
        sender.reset();
    }

    private MockHttpSession signUpAndLogin(String email) throws Exception {
        TestAccounts.create(accountService, email, "手機");
        MvcResult login = mvc.perform(post("/login").with(csrf())
                .param("email", email).param("password", "correct-horse")).andReturn();
        return (MockHttpSession) login.getRequest().getSession(false);
    }

    private static String subscriptionJson(String endpoint) {
        return "{\"endpoint\":\"" + endpoint + "\",\"keys\":{\"p256dh\":\"" + PushServiceTest.validPublicKey()
                + "\",\"auth\":\"" + PushServiceTest.validAuth() + "\"}}";
    }

    @Test
    void pwaFilesAreReachableWithoutLoggingIn() throws Exception {
        mvc.perform(get("/manifest.json")).andExpect(status().isOk())
                .andExpect(content().string(containsString("\"display\": \"standalone\"")))
                .andExpect(content().string(containsString("icon-512.png")));
        mvc.perform(get("/sw.js")).andExpect(status().isOk())
                .andExpect(content().string(containsString("addEventListener('push'")));
        mvc.perform(get("/offline.html")).andExpect(status().isOk());
        mvc.perform(get("/icons/icon-192.png")).andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/png"));
        mvc.perform(get("/icons/icon-maskable-512.png")).andExpect(status().isOk());
        mvc.perform(get("/js/pwa.js")).andExpect(status().isOk());
    }

    @Test
    void everyPageLinksTheManifestAndRegistersTheServiceWorker() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isOk())
                .andExpect(content().string(containsString("rel=\"manifest\"")))
                .andExpect(content().string(containsString("name=\"theme-color\"")))
                .andExpect(content().string(containsString("/js/pwa.js")))
                .andExpect(content().string(containsString("data-sw=\"/sw.js\"")));
    }

    @Test
    void theServiceWorkerNeverCachesPrivatePages() throws Exception {
        // 不在 install 預先快取任何登入後的頁面,也沒有把一般換頁寫進快取。
        String script = mvc.perform(get("/sw.js")).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(script)
                .contains("var PRECACHE = ['/offline.html', '/css/app.css', '/icons/icon-192.png'];")
                .contains("request.mode === 'navigate'");
        org.assertj.core.api.Assertions.assertThat(script.indexOf("cache.put")).isGreaterThan(0);
        // cache.put 只出現在 /css/ 與 /icons/ 的靜態檔案分支裡。
        int put = script.indexOf("cache.put");
        org.assertj.core.api.Assertions.assertThat(script.lastIndexOf("url.pathname.indexOf('/css/')", put)).isGreaterThan(0);
    }

    @Test
    void pushEndpointsNeedLogin() throws Exception {
        mvc.perform(get("/push/public-key")).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/push/subscribe").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(redirectedUrl("/login"));
        mvc.perform(get("/settings")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void subscribeAndTestAndUnsubscribe() throws Exception {
        MockHttpSession session = signUpAndLogin("pwa.push@example.com");

        String key = mvc.perform(get("/push/public-key").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(key).hasSize(87);

        String endpoint = "https://fcm.googleapis.com/fcm/send/web" + System.nanoTime();
        mvc.perform(post("/push/subscribe").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(subscriptionJson(endpoint)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
        mvc.perform(get("/settings").session(session)).andExpect(content().string(containsString("目前有 1 個裝置開啟提醒")));

        mvc.perform(post("/push/test").session(session).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.delivered").value(1));
        org.assertj.core.api.Assertions.assertThat(sender.sent()).singleElement()
                .satisfies(s -> org.assertj.core.api.Assertions.assertThat(s.payload()).contains("Itinerary 測試通知"));

        mvc.perform(post("/push/unsubscribe").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endpoint\":\"" + endpoint + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/push/test").session(session).with(csrf()))
                .andExpect(jsonPath("$.delivered").value(0));
    }

    @Test
    void badSubscriptionsAreRefusedAndCsrfIsRequired() throws Exception {
        MockHttpSession session = signUpAndLogin("pwa.bad@example.com");

        mvc.perform(post("/push/subscribe").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(subscriptionJson("https://localhost/internal")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.ok").value(false));
        mvc.perform(post("/push/subscribe").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endpoint\":\"https://fcm.googleapis.com/x\",\"keys\":{\"p256dh\":\"AAAA\",\"auth\":\"AAAA\"}}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/push/subscribe").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endpoint\":\"https://fcm.googleapis.com/x\"}"))
                .andExpect(status().isBadRequest());
        // 沒帶 CSRF 憑證:伺服器拒絕,別的網站不能代替使用者訂閱。
        mvc.perform(post("/push/subscribe").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(subscriptionJson("https://fcm.googleapis.com/fcm/send/x")))
                .andExpect(status().isForbidden());
    }

    @Test
    void settingsPageShowsTheIcsUrlAndTheReminderChoices() throws Exception {
        MockHttpSession session = signUpAndLogin("pwa.settings@example.com");

        String page = mvc.perform(get("/settings").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("活動提醒通知")))
                .andExpect(content().string(containsString("10 分鐘前")))
                .andExpect(content().string(containsString("1 小時前")))
                .andExpect(content().string(containsString("webcal://")))
                .andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("(/ics/[A-Za-z0-9_-]+\\.ics)").matcher(page);
        org.assertj.core.api.Assertions.assertThat(m.find()).isTrue();
        String icsPath = m.group(1);

        // 訂閱網址不用登入就能讀,內容是 text/calendar。
        mvc.perform(get(icsPath)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/calendar;charset=UTF-8"))
                .andExpect(content().string(containsString("BEGIN:VCALENDAR")));
        mvc.perform(get("/ics/not-a-real-token.ics")).andExpect(status().isNotFound());

        // 重設後舊網址失效,新網址可用。
        mvc.perform(post("/settings/ics/regenerate").session(session).with(csrf()))
                .andExpect(redirectedUrl("/settings?regenerated"));
        mvc.perform(get(icsPath)).andExpect(status().isNotFound());
        String after = mvc.perform(get("/settings").session(session)).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(after).doesNotContain(icsPath);
    }

    @Test
    void settingsPageIsCalledSettingsAndHasFourTitleButtons() throws Exception {
        MockHttpSession session = signUpAndLogin("pwa.tiles@example.com");
        String page = mvc.perform(get("/settings").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(page)
                .contains("<h1>設定</h1>").contains(">設定</a>").doesNotContain("手機與提醒")
                .contains("/css/settings.css");
        // 四個標題按鈕,各自對應一個一開始收起的區塊
        for (String id : new String[] {"theme", "password", "push-section", "ics"}) {
            org.assertj.core.api.Assertions.assertThat(page)
                    .contains("data-target=\"" + id + "\"")
                    .containsPattern("<section id=\"" + id + "\" class=\"settings-panel\" hidden");
        }
        org.assertj.core.api.Assertions.assertThat(page.split("class=\"settings-tile\"", -1)).hasSize(5);
        mvc.perform(get("/css/settings.css")).andExpect(status().isOk());
    }

    @Test
    void reminderTimeCanBeChangedButOnlyToAllowedValues() throws Exception {
        MockHttpSession session = signUpAndLogin("pwa.reminder@example.com");

        mvc.perform(post("/settings/reminder").session(session).with(csrf()).param("minutes", "30"))
                .andExpect(redirectedUrl("/settings?reminderSaved"));
        mvc.perform(get("/settings").session(session))
                .andExpect(content().string(containsString("value=\"30\" selected")));
        mvc.perform(post("/settings/reminder").session(session).with(csrf()).param("minutes", "7"))
                .andExpect(redirectedUrl("/settings?reminderError"));
        mvc.perform(get("/settings").session(session))
                .andExpect(content().string(not(containsString("value=\"7\""))));
    }
}