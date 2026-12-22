package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import app.itinerary.user.AppUserRepository;
import app.itinerary.user.EmailAlreadyUsedException;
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

/** 帳號管理的分頁(每頁 20 筆)與搜尋(名稱或 Email 部分字串、不分大小寫),都在資料庫做。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAccountListTest {

    @Autowired MockMvc mvc;
    @Autowired UserService accounts;
    @Autowired AppUserRepository users;

    /** 建立 count 個一般使用者(不設密碼,省掉 bcrypt;重跑時已存在就沿用)。 */
    private void seed(String prefix, String namePrefix, int count) {
        for (int i = 1; i <= count; i++) {
            String n = String.format(count > 99 ? "%03d" : "%02d", i);
            try {
                accounts.register(prefix + n + "@example.com", null, namePrefix + n, UserRole.MEMBER);
            } catch (EmailAlreadyUsedException alreadyThere) {
                // 同一個測試資料庫裡重跑
            }
        }
    }

    private MockHttpSession admin(String email) throws Exception {
        TestAccounts.create(accounts, email, "清單管理員", UserRole.ADMIN);
        MvcResult result = mvc.perform(post("/admin/login").with(csrf()).param("email", email)
                .param("password", "correct-horse")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/admin/users");
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private String list(MockHttpSession session, String q, Integer page) throws Exception {
        var request = get("/admin/users").session(session);
        if (q != null) {
            request = request.param("q", q);
        }
        if (page != null) {
            request = request.param("page", String.valueOf(page));
        }
        return mvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    /** 畫面上的帳號卡片數(每張別人的卡片都有一個層級下拉)。 */
    private static int cards(String html) {
        return html.split("data-original-role=\"", -1).length - 1;
    }

    @Test
    void searchResultsArePagedTwentyAtATime() throws Exception {
        seed("pg45.", "分頁測試", 45);
        MockHttpSession admin = admin("list.a1@example.com");

        String first = list(admin, "pg45.", null);
        assertThat(cards(first)).isEqualTo(20);
        assertThat(first).contains("符合「pg45.」的帳號共 45 個,第 1 / 3 頁")
                .contains("pg45.01@example.com").doesNotContain("pg45.21@example.com")
                .contains("href=\"/admin/users?q=pg45.&amp;page=2\"").contains("下一頁");

        assertThat(cards(list(admin, "pg45.", 2))).isEqualTo(20);
        String last = list(admin, "pg45.", 3);
        assertThat(cards(last)).isEqualTo(5);
        assertThat(last).contains("第 3 / 3 頁").contains("pg45.45@example.com")
                .contains("href=\"/admin/users?q=pg45.&amp;page=2\"");
        // 頁碼超過最後一頁就給最後一頁,不是空白
        assertThat(cards(list(admin, "pg45.", 99))).isEqualTo(5);
        assertThat(cards(list(admin, "pg45.", -3))).isEqualTo(20);
    }

    @Test
    void searchMatchesPartOfTheNameOrEmailIgnoringCase() throws Exception {
        seed("pg45.", "分頁測試", 45);
        MockHttpSession admin = admin("list.a2@example.com");

        assertThat(cards(list(admin, "PG45.0", null))).as("Email 部分字串、不分大小寫").isEqualTo(9);
        assertThat(cards(list(admin, "分頁測試1", null))).as("名稱部分字串").isEqualTo(10);
        assertThat(cards(list(admin, "  pg45.4  ", null))).as("前後空白不算").isEqualTo(6);
    }

    @Test
    void wildcardCharactersAreMatchedLiterally() throws Exception {
        seed("pg45.", "分頁測試", 45);
        MockHttpSession admin = admin("list.a3@example.com");

        // 沒跳脫的話 _ 會配任一字元,pg45._1 就會找到 pg45.01、pg45.11…
        String underscore = list(admin, "pg45._1", null);
        assertThat(cards(underscore)).isZero();
        assertThat(underscore).contains("找不到名稱或 Email 含有「").contains("pg45._1").contains("清除搜尋");
        assertThat(cards(list(admin, "%", null))).isZero();
    }

    @Test
    void manyPagesShowAShortenedPager() throws Exception {
        seed("pgmany.", "很多頁", 150);
        MockHttpSession admin = admin("list.a4@example.com");

        String first = list(admin, "pgmany.", null);
        assertThat(first).contains("第 1 / 8 頁").contains("…")
                .contains("aria-label=\"第 8 頁\"").doesNotContain("aria-label=\"第 5 頁\"");
        String middle = list(admin, "pgmany.", 5);
        assertThat(middle).contains("aria-label=\"第 4 頁\"").contains("aria-label=\"第 6 頁\"")
                .doesNotContain("aria-label=\"第 2 頁\"");
    }

    @Test
    void theClearSearchLinkOnlyShowsWhileSearching() throws Exception {
        MockHttpSession admin = admin("list.a5@example.com");
        assertThat(list(admin, null, null)).doesNotContain("清除搜尋").contains("action=\"/admin/users\"")
                .contains("admin-role-dirty.js");
        assertThat(list(admin, "list.a5", null)).contains("清除搜尋").contains("value=\"list.a5\"");
    }

    @Test
    void actionsReturnToTheSamePageAndSearch() throws Exception {
        seed("pg45.", "分頁測試", 45);
        MockHttpSession admin = admin("list.a6@example.com");
        Long target = users.findByEmailIgnoreCase("pg45.25@example.com").orElseThrow().getId();

        mvc.perform(post("/admin/users/" + target + "/role").session(admin).with(csrf())
                        .param("role", "CREATOR").param("q", "pg45.").param("page", "2"))
                .andExpect(redirectedUrl("/admin/users?q=pg45.&page=2"));
        mvc.perform(post("/admin/users/" + target + "/enabled").session(admin).with(csrf())
                        .param("enabled", "false").param("q", "pg45.").param("page", "2"))
                .andExpect(redirectedUrl("/admin/users?q=pg45.&page=2"));
        mvc.perform(post("/admin/users/" + target + "/enabled").session(admin).with(csrf())
                        .param("enabled", "true").param("q", "pg45.").param("page", "2"))
                .andExpect(redirectedUrl("/admin/users?q=pg45.&page=2"));
        mvc.perform(post("/admin/users/" + target + "/email").session(admin).with(csrf())
                        .param("email", "pg45.25@example.com").param("q", "pg45.").param("page", "2"))
                .andExpect(redirectedUrl("/admin/users?q=pg45.&page=2"));
        mvc.perform(post("/admin/users/" + target + "/password").session(admin).with(csrf())
                        .param("password", "new-password-1").param("passwordConfirm", "different")
                        .param("q", "pg45.").param("page", "2"))
                .andExpect(redirectedUrl("/admin/users?q=pg45.&page=2"));
        mvc.perform(post("/admin/users").session(admin).with(csrf()).param("email", "list.new1@example.com")
                        .param("displayName", "新帳號").param("role", "MEMBER").param("q", "分頁 測試").param("page", "3"))
                .andExpect(redirectedUrl("/admin/users?q=%E5%88%86%E9%A0%81+%E6%B8%AC%E8%A9%A6&page=3"));
        // 沒搜尋、第 1 頁就回到乾淨的網址
        mvc.perform(post("/admin/users/" + target + "/role").session(admin).with(csrf()).param("role", "MEMBER"))
                .andExpect(redirectedUrl("/admin/users"));
        assertThat(users.findByEmailIgnoreCase("pg45.25@example.com").orElseThrow().getRole()).isEqualTo(UserRole.MEMBER);
    }

    @Test
    void theListIsStillAdminsOnly() throws Exception {
        TestAccounts.create(accounts, "list.c1@example.com", "建立者", UserRole.CREATOR);
        MvcResult login = mvc.perform(post("/login").with(csrf()).param("email", "list.c1@example.com")
                .param("password", "correct-horse")).andReturn();
        MockHttpSession creator = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/admin/users").param("q", "pg45.")).andExpect(redirectedUrl("/admin/login"));
        mvc.perform(get("/admin/users").param("q", "pg45.").session(creator)).andExpect(redirectedUrl("/admin/login"));
    }
}
