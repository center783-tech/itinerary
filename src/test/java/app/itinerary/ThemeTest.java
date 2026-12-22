package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import app.itinerary.user.AppUserRepository;
import app.itinerary.user.Theme;
import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 每個使用者自己的介面顏色(主題色與明暗模式)。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ThemeTest {

    @Autowired MockMvc mvc;
    @Autowired UserService accountService;
    @Autowired AppUserRepository users;

    @Test
    void acceptsOnlyHexColorsAndKnownModes() {
        assertThat(Theme.of("#AABBCC", "dark")).isEqualTo(new Theme("#aabbcc", "dark"));
        assertThat(Theme.of("", "system").accent()).isNull();
        assertThat(Theme.of(null, "light").effectiveAccent()).isEqualTo(Theme.DEFAULT_ACCENT);
        for (String bad : new String[] {"red", "#fff", "#12345g", "#aabbccdd", "javascript:alert(1)", "#aabbcc;}body{display:none"}) {
            assertThatThrownBy(() -> Theme.of(bad, "system")).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> Theme.of("#aabbcc", "purple")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void textOnTheAccentStaysReadable() {
        assertThat(new Theme("#ffff00", "system").onAccent()).isEqualTo("#111111"); // 淺色主題色用深字
        assertThat(new Theme("#ffffff", "system").onAccent()).isEqualTo("#111111");
        assertThat(new Theme("#000000", "system").onAccent()).isEqualTo("#ffffff");
        for (String preset : Theme.PRESETS) { // 設定頁的快速選色都維持白字
            assertThat(new Theme(preset, "system").onAccent()).as(preset).isEqualTo("#ffffff");
        }
    }

    @Test
    void cssCarriesTheAccentAndTheColorScheme() {
        assertThat(new Theme("#16a34a", "dark").css())
                .isEqualTo(":root{--accent:#16a34a;--on-accent:#ffffff;color-scheme:dark}");
        assertThat(Theme.DEFAULT.css()).contains("--accent:#4f7cff").contains("color-scheme:light dark");
    }

    private MockHttpSession login(String url, String email) throws Exception {
        MvcResult result = mvc.perform(post(url).with(csrf()).param("email", email).param("password", "correct-horse"))
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private String body(String url, MockHttpSession session) throws Exception {
        return mvc.perform(get(url).session(session)).andReturn().getResponse().getContentAsString();
    }

    @Test
    void userThemeIsSavedAndAppliedToEveryPageOnlyForThatUser() throws Exception {
        TestAccounts.create(accountService, "theme.t1@example.com", "主題一", UserRole.MEMBER);
        TestAccounts.create(accountService, "theme.t1.other@example.com", "主題別人", UserRole.MEMBER);
        MockHttpSession me = login("/login", "theme.t1@example.com");
        MockHttpSession other = login("/login", "theme.t1.other@example.com");

        assertThat(body("/settings", me)).contains("介面顏色").contains("--accent:#4f7cff");

        mvc.perform(post("/settings/theme").session(me).with(csrf()).param("accent", "#E11D48").param("mode", "dark"))
                .andExpect(redirectedUrl("/settings?themeSaved"));
        assertThat(users.findByEmailIgnoreCase("theme.t1@example.com").orElseThrow().getThemeAccent()).isEqualTo("#e11d48");
        for (String url : new String[] {"/", "/calendars", "/booking", "/settings"}) {
            assertThat(body(url, me)).as(url).contains(":root{--accent:#e11d48;--on-accent:#ffffff;color-scheme:dark}");
        }
        // 別人不受影響
        assertThat(body("/", other)).doesNotContain("#e11d48").contains("--accent:#4f7cff");

        // 還原預設:主題色空白
        mvc.perform(post("/settings/theme").session(me).with(csrf()).param("accent", "").param("mode", "system"))
                .andExpect(redirectedUrl("/settings?themeSaved"));
        assertThat(users.findByEmailIgnoreCase("theme.t1@example.com").orElseThrow().getThemeAccent()).isNull();
        assertThat(body("/", me)).contains("--accent:#4f7cff").contains("color-scheme:light dark");
    }

    @Test
    void invalidThemeIsRejectedAndNotSaved() throws Exception {
        TestAccounts.create(accountService, "theme.t2@example.com", "主題二", UserRole.MEMBER);
        MockHttpSession me = login("/login", "theme.t2@example.com");

        mvc.perform(post("/settings/theme").session(me).with(csrf())
                        .param("accent", "#fff;}body{display:none").param("mode", "dark"))
                .andExpect(redirectedUrl("/settings?themeError"));
        mvc.perform(post("/settings/theme").session(me).with(csrf()).param("accent", "#112233").param("mode", "neon"))
                .andExpect(redirectedUrl("/settings?themeError"));
        assertThat(users.findByEmailIgnoreCase("theme.t2@example.com").orElseThrow().getThemeAccent()).isNull();
        assertThat(body("/", me)).doesNotContain("display:none");
    }

    @Test
    void adminHasItsOwnThemeInTheBackOffice() throws Exception {
        TestAccounts.create(accountService, "theme.t3@example.com", "主題管理員", UserRole.ADMIN);
        MockHttpSession admin = login("/admin/login", "theme.t3@example.com");

        // 介面設定是獨立的一頁,不在帳號管理頁裡;兩頁用頂列的連結互相切換
        String settings = body("/admin/theme", admin);
        assertThat(settings).contains("介面設定").contains("介面顏色").contains("action=\"/admin/theme\"")
                .contains("href=\"/admin/users\"").contains("href=\"/admin/security\"");
        // 帳號管理頁不再有顏色表單(layout 的註解裡也有「介面顏色」四個字,所以檢查表單本身)
        assertThat(body("/admin/users", admin)).doesNotContain("id=\"theme-accent\"")
                .doesNotContain("action=\"/admin/theme\"").contains("href=\"/admin/theme\"");
        assertThat(settings).contains("id=\"theme-accent\"");
        // 儲存後停留在介面設定頁(不是跳回帳號管理)
        mvc.perform(post("/admin/theme").session(admin).with(csrf()).param("accent", "#9333ea").param("mode", "light"))
                .andExpect(redirectedUrl("/admin/theme"))
                .andExpect(flash().attribute("message", "已儲存介面顏色"));
        assertThat(body("/admin/theme", admin)).contains(":root{--accent:#9333ea;--on-accent:#ffffff;color-scheme:light}");
        assertThat(body("/admin/users", admin)).contains(":root{--accent:#9333ea;--on-accent:#ffffff;color-scheme:light}");
        mvc.perform(post("/admin/theme").session(admin).with(csrf()).param("accent", "bad").param("mode", "light"))
                .andExpect(redirectedUrl("/admin/theme"))
                .andExpect(flash().attribute("error", "顏色格式不正確"));
    }

    @Test
    void theAdminThemePageIsForAdminsOnly() throws Exception {
        TestAccounts.create(accountService, "theme.t4@example.com", "一般建立者", UserRole.CREATOR);
        MockHttpSession creator = login("/login", "theme.t4@example.com");

        mvc.perform(get("/admin/theme")).andExpect(redirectedUrl("/admin/login"));
        mvc.perform(get("/admin/theme").session(creator)).andExpect(redirectedUrl("/admin/login"));
        mvc.perform(post("/admin/theme").session(creator).with(csrf()).param("accent", "#9333ea").param("mode", "light"))
                .andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void loginPageUsesTheDefaultTheme() throws Exception {
        assertThat(mvc.perform(get("/login")).andReturn().getResponse().getContentAsString())
                .contains("--accent:#4f7cff");
    }
}
