package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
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

/** 管理員後台:新增帳號、層級、重設密碼、停用。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminFlowTest {

    @Autowired MockMvc mvc;
    @Autowired UserService accountService;
    @Autowired AppUserRepository users;
    @Autowired app.itinerary.calendar.CalendarRepository calendarRepository;

    private MockHttpSession login(String email, String password) throws Exception {
        return login("/login", "/", email, password);
    }

    private MockHttpSession login(String url, String expectedRedirect, String email, String password) throws Exception {
        MvcResult result = mvc.perform(post(url).with(csrf()).param("email", email).param("password", password))
                .andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).as("登入 " + email).isEqualTo(expectedRedirect);
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    /** 管理員從獨立的 /admin/login 登入,其他層級從 /login 登入。 */
    private MockHttpSession account(String email, String name, UserRole role) throws Exception {
        TestAccounts.create(accountService, email, name, role);
        return role == UserRole.ADMIN
                ? login("/admin/login", "/admin/users", email, "correct-horse")
                : login(email, "correct-horse");
    }

    private Long idOf(String email) {
        return users.findByEmailIgnoreCase(email).orElseThrow().getId();
    }

    private String body(String url, MockHttpSession session) throws Exception {
        return mvc.perform(get(url).session(session)).andReturn().getResponse().getContentAsString();
    }

    @Test
    void roleDropdownMarksOnlyAnUnsavedCardAsDirty() throws Exception {
        MockHttpSession admin = account("admin.role-dirty@example.com", "角色管理員", UserRole.ADMIN);
        TestAccounts.create(accountService, "admin.role-member@example.com", "角色一般", UserRole.MEMBER);
        TestAccounts.create(accountService, "admin.role-creator@example.com", "角色建立者", UserRole.CREATOR);

        // 帳號清單有分頁(每頁 20 筆),用搜尋把這兩個帳號找出來,不管測試資料庫裡已有多少帳號
        String body = body("/admin/users?q=admin.role-", admin);
        assertThat(body).contains("data-original-role=\"MEMBER\"")
                .contains("data-original-role=\"CREATOR\"")
                .contains("/js/admin-role-dirty.js");

        String script = mvc.perform(get("/js/admin-role-dirty.js")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(script).contains("role-dirty").contains("pageshow").contains("select.value !== select.dataset.originalRole");

        String css = mvc.perform(get("/css/app.css")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(css).contains(".admin-users li.role-dirty").contains("light-dark");
    }

    @Test
    void onlyAdminsSeeTheBackOffice() throws Exception {
        MockHttpSession admin = account("admin.a1@example.com", "管理員一", UserRole.ADMIN);
        MockHttpSession creator = account("admin.a1.creator@example.com", "建立者一", UserRole.CREATOR);

        assertThat(body("/admin/users?q=admin.a1.creator", admin)).contains("帳號管理").contains("admin.a1.creator@example.com")
                .contains("密碼").doesNotContain("只用 Google 登入就留空");
        // 一般使用者的登入在後台等於沒登入,會被帶去管理員登入頁
        mvc.perform(get("/admin/users").session(creator)).andExpect(redirectedUrl("/admin/login"));
        mvc.perform(post("/admin/users").session(creator).with(csrf())
                        .param("email", "sneaky@example.com").param("displayName", "偷建").param("role", "ADMIN"))
                .andExpect(redirectedUrl("/admin/login"));
        assertThat(body("/", creator)).doesNotContain("/admin/users");
        assertThat(users.findByEmailIgnoreCase("sneaky@example.com")).isEmpty();
    }

    @Test
    void adminHasItsOwnLoginAndNoCalendarSite() throws Exception {
        TestAccounts.create(accountService, "admin.a9@example.com", "管理員九", UserRole.ADMIN);
        TestAccounts.create(accountService, "admin.a9.user@example.com", "一般九", UserRole.MEMBER);
        Long adminId = idOf("admin.a9@example.com");

        // 管理員不能從一般登入頁登入,一般使用者也不能從管理員登入頁登入
        mvc.perform(post("/login").with(csrf()).param("email", "admin.a9@example.com").param("password", "correct-horse"))
                .andExpect(redirectedUrl("/login?error"));
        mvc.perform(post("/admin/login").with(csrf()).param("email", "admin.a9.user@example.com")
                .param("password", "correct-horse")).andExpect(redirectedUrl("/admin/login?error"));
        mvc.perform(post("/admin/login").with(csrf()).param("email", "admin.a9@example.com").param("password", "wrong-pass"))
                .andExpect(redirectedUrl("/admin/login?error"));

        // 管理員登入頁沒有 Google 登入
        assertThat(mvc.perform(get("/admin/login")).andReturn().getResponse().getContentAsString())
                .contains("管理員登入").doesNotContain("Google");
        // 沒登入開後台,導到管理員登入頁
        mvc.perform(get("/admin/users")).andExpect(redirectedUrl("/admin/login"));

        MockHttpSession admin = login("/admin/login", "/admin/users", "admin.a9@example.com", "correct-horse");
        assertThat(body("/admin/users", admin)).contains("action=\"/admin/logout\"")
                .doesNotContain("/calendars").doesNotContain("/booking");
        // 管理員的登入在一般網站等於沒登入:用不了日曆、預約、設定
        for (String url : new String[] {"/", "/calendars", "/booking", "/settings"}) {
            mvc.perform(get(url).session(admin)).andExpect(redirectedUrl("/login"));
        }
        // 管理員沒有個人行事曆
        assertThat(calendarRepository.existsByOwnerIdAndPersonalTrue(adminId)).isFalse();

        mvc.perform(post("/admin/logout").session(admin).with(csrf())).andExpect(redirectedUrl("/admin/login?logout"));
        mvc.perform(get("/admin/users").session(admin)).andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void adminAndUserCanBeSignedInInTheSameBrowserAtOnce() throws Exception {
        TestAccounts.create(accountService, "admin.a10@example.com", "管理員十", UserRole.ADMIN);
        TestAccounts.create(accountService, "admin.a10.user@example.com", "一般十", UserRole.MEMBER);

        // 同一個 session(同一個瀏覽器)先登入一般使用者,再登入管理員
        MockHttpSession session = login("admin.a10.user@example.com", "correct-horse");
        MvcResult result = mvc.perform(post("/admin/login").session(session).with(csrf())
                .param("email", "admin.a10@example.com").param("password", "correct-horse")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/admin/users");
        MockHttpSession both = (MockHttpSession) result.getRequest().getSession(false);

        assertThat(body("/", both)).contains("一般十");
        assertThat(body("/admin/users", both)).contains("管理員十");

        // 各自登出只登出自己那一邊
        mvc.perform(post("/admin/logout").session(both).with(csrf())).andExpect(redirectedUrl("/admin/login?logout"));
        mvc.perform(get("/admin/users").session(both)).andExpect(redirectedUrl("/admin/login"));
        assertThat(body("/", both)).contains("一般十");

        MockHttpSession again = (MockHttpSession) mvc.perform(post("/admin/login").session(both).with(csrf())
                .param("email", "admin.a10@example.com").param("password", "correct-horse"))
                .andReturn().getRequest().getSession(false);
        mvc.perform(post("/logout").session(again).with(csrf())).andExpect(redirectedUrl("/login?logout"));
        mvc.perform(get("/").session(again)).andExpect(redirectedUrl("/login"));
        assertThat(body("/admin/users", again)).contains("管理員十");
    }

    @Test
    void adminCreatesAMemberWhoCannotCreateBookingPagesUntilPromoted() throws Exception {
        MockHttpSession admin = account("admin.a2@example.com", "管理員二", UserRole.ADMIN);
        mvc.perform(post("/admin/users").session(admin).with(csrf())
                        .param("email", " Admin.A2.Member@Example.com ").param("displayName", "新朋友")
                        .param("password", "member-pass").param("role", "MEMBER"))
                .andExpect(redirectedUrl("/admin/users"))
                .andExpect(flash().attribute("message", containsString("admin.a2.member@example.com")));
        mvc.perform(post("/admin/users").session(admin).with(csrf())
                        .param("email", "admin.a2.member@example.com").param("displayName", "重複")
                        .param("password", "member-pass").param("role", "MEMBER"))
                .andExpect(flash().attribute("error", containsString("已經有帳號")));
        mvc.perform(post("/admin/users").session(admin).with(csrf())
                        .param("email", "admin.a2.short@example.com").param("displayName", "短密碼")
                        .param("password", "short").param("role", "MEMBER"))
                .andExpect(flash().attribute("error", containsString("密碼至少")));
        // 新增帳號不能直接開管理員(表單沒有這個選項,伺服器也擋)
        assertThat(body("/admin/users", admin).split("<h2>所有帳號</h2>")[0]).doesNotContain("value=\"ADMIN\"");
        mvc.perform(post("/admin/users").session(admin).with(csrf())
                        .param("email", "admin.a2.boss@example.com").param("displayName", "想當老大")
                        .param("password", "member-pass").param("role", "ADMIN"))
                .andExpect(flash().attribute("error", containsString("不能選管理員")));
        assertThat(users.findByEmailIgnoreCase("admin.a2.boss@example.com")).isEmpty();

        MockHttpSession member = login("admin.a2.member@example.com", "member-pass");
        assertThat(body("/booking", member)).contains("不能建立預約頁").doesNotContain("/booking/new");
        mvc.perform(get("/booking/new").session(member)).andExpect(status().isForbidden());
        mvc.perform(post("/booking").session(member).with(csrf()).param("title", "偷建"))
                .andExpect(status().isForbidden());

        // 升為建立者:同一個登入狀態下一個請求就生效(權限以資料庫為準)。
        mvc.perform(post("/admin/users/" + idOf("admin.a2.member@example.com") + "/role").session(admin).with(csrf())
                .param("role", "CREATOR")).andExpect(flash().attribute("message", "已變更層級"));
        mvc.perform(get("/booking/new").session(member)).andExpect(status().isOk());
    }

    @Test
    void googleOnlyAccountHasNoPassword() throws Exception {
        MockHttpSession admin = account("admin.a3@example.com", "管理員三", UserRole.ADMIN);
        mvc.perform(post("/admin/users").session(admin).with(csrf())
                .param("email", "admin.a3.google@example.com").param("displayName", "只用 Google")
                .param("password", "").param("role", "CREATOR"));
        AppUser created = users.findByEmailIgnoreCase("admin.a3.google@example.com").orElseThrow();
        assertThat(created.getPasswordHash()).isNull();
        assertThat(created.getRole()).isEqualTo(UserRole.CREATOR);
        assertThat(body("/admin/users?q=admin.a3.google", admin)).contains("只用 Google");

        // 伺服器不讓人在後台升成管理員(其他管理員那列仍會顯示他目前的層級)
        mvc.perform(post("/admin/users/" + created.getId() + "/role").session(admin).with(csrf()).param("role", "ADMIN"))
                .andExpect(flash().attribute("error", containsString("不能在後台設定管理員")));
        assertThat(users.findById(created.getId()).orElseThrow().getRole()).isEqualTo(UserRole.CREATOR);
    }

    @Test
    void userChangesOwnPasswordOnlyAfterConfirmingTheOldOne() throws Exception {
        MockHttpSession me = account("admin.a8@example.com", "改密碼的人", UserRole.MEMBER);
        Long id = idOf("admin.a8@example.com");
        String url = "/settings/password";

        mvc.perform(post(url).session(me).with(csrf()).param("oldPassword", "wrong-old-pass")
                        .param("newPassword", "fresh-pass-1").param("passwordConfirm", "fresh-pass-1"))
                .andExpect(flash().attribute("passwordError", "目前的密碼不正確"));
        mvc.perform(post(url).session(me).with(csrf()).param("oldPassword", "correct-horse")
                        .param("newPassword", "fresh-pass-1").param("passwordConfirm", "fresh-pass-2"))
                .andExpect(flash().attribute("passwordError", "兩次輸入的新密碼不一致"));
        mvc.perform(post(url).session(me).with(csrf()).param("oldPassword", "correct-horse")
                        .param("newPassword", "short").param("passwordConfirm", "short"))
                .andExpect(flash().attribute("passwordError", containsString("密碼至少")));
        mvc.perform(post(url).session(me).with(csrf()).param("oldPassword", "correct-horse")
                        .param("newPassword", "correct-horse").param("passwordConfirm", "correct-horse"))
                .andExpect(flash().attribute("passwordError", containsString("不能和目前的密碼一樣")));
        login("admin.a8@example.com", "correct-horse");

        mvc.perform(post(url).session(me).with(csrf()).param("oldPassword", "correct-horse")
                        .param("newPassword", "fresh-pass-1").param("passwordConfirm", "fresh-pass-1"))
                .andExpect(flash().attribute("passwordSaved", "密碼已更新"));
        login("admin.a8@example.com", "fresh-pass-1");
        MvcResult oldLogin = mvc.perform(post("/login").with(csrf()).param("email", "admin.a8@example.com")
                .param("password", "correct-horse")).andReturn();
        assertThat(oldLogin.getResponse().getRedirectedUrl()).isNotEqualTo("/");

        // 只用 Google 的帳號沒有密碼可以比對,不能自己設定
        MockHttpSession admin = account("admin.a8.boss@example.com", "管理員八", UserRole.ADMIN);
        mvc.perform(post("/admin/users").session(admin).with(csrf()).param("email", "admin.a8.google@example.com")
                .param("displayName", "只用 Google").param("password", "").param("role", "MEMBER"));
        assertThat(users.findById(id)).isPresent();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> accountService.changePassword(
                        idOf("admin.a8.google@example.com"), "anything", "fresh-pass-9"))
                .hasMessageContaining("只用 Google");

        // 管理員重設別人的密碼不需要舊密碼
        mvc.perform(post("/admin/users/" + id + "/password").session(admin).with(csrf())
                        .param("password", "admin-set-pass").param("passwordConfirm", "admin-set-pass"))
                .andExpect(flash().attribute("message", "已重設密碼"));
        login("admin.a8@example.com", "admin-set-pass");
    }

    @Test
    void adminChangesAnEmailAndTheNewOneLogsIn() throws Exception {
        MockHttpSession admin = account("admin.a7@example.com", "管理員七", UserRole.ADMIN);
        account("admin.a7.old@example.com", "舊信箱", UserRole.MEMBER);
        account("admin.a7.taken@example.com", "已占用", UserRole.MEMBER);
        Long id = idOf("admin.a7.old@example.com");

        mvc.perform(post("/admin/users/" + id + "/email").session(admin).with(csrf()).param("email", " Admin.A7.New@Example.com "))
                .andExpect(flash().attribute("message", "已修改 Email"));
        assertThat(users.findById(id).orElseThrow().getEmail()).isEqualTo("admin.a7.new@example.com");
        login("admin.a7.new@example.com", "correct-horse");

        mvc.perform(post("/admin/users/" + id + "/email").session(admin).with(csrf()).param("email", "admin.a7.taken@example.com"))
                .andExpect(flash().attribute("error", containsString("已經有帳號")));
        mvc.perform(post("/admin/users/" + id + "/email").session(admin).with(csrf()).param("email", "不是信箱"))
                .andExpect(flash().attribute("error", containsString("正確的 Email")));
        assertThat(users.findById(id).orElseThrow().getEmail()).isEqualTo("admin.a7.new@example.com");

        // 管理員的 Email 不能改(包含自己的)
        mvc.perform(post("/admin/users/" + idOf("admin.a7@example.com") + "/email").session(admin).with(csrf())
                        .param("email", "admin.a7.changed@example.com"))
                .andExpect(flash().attribute("error", containsString("管理員的 Email 不能修改")));
        assertThat(users.findByEmailIgnoreCase("admin.a7@example.com")).isPresent();

        MockHttpSession member = login("admin.a7.taken@example.com", "correct-horse");
        mvc.perform(post("/admin/users/" + id + "/email").session(member).with(csrf()).param("email", "hijack@example.com"))
                .andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void disablingLogsTheAccountOutAndBlocksLogin() throws Exception {
        MockHttpSession admin = account("admin.a4@example.com", "管理員四", UserRole.ADMIN);
        MockHttpSession friend = account("admin.a4.friend@example.com", "朋友四", UserRole.MEMBER);
        Long friendId = idOf("admin.a4.friend@example.com");

        mvc.perform(post("/admin/users/" + friendId + "/enabled").session(admin).with(csrf()).param("enabled", "false"))
                .andExpect(flash().attribute("message", "已停用帳號"));
        mvc.perform(get("/").session(friend)).andExpect(redirectedUrl("/login?disabled"));
        mvc.perform(post("/login").with(csrf()).param("email", "admin.a4.friend@example.com")
                .param("password", "correct-horse")).andExpect(redirectedUrl("/login?error"));

        mvc.perform(post("/admin/users/" + friendId + "/enabled").session(admin).with(csrf()).param("enabled", "true"));
        login("admin.a4.friend@example.com", "correct-horse");
    }

    @Test
    void resetPasswordAndSelfProtection() throws Exception {
        MockHttpSession admin = account("admin.a5@example.com", "管理員五", UserRole.ADMIN);
        account("admin.a5.friend@example.com", "朋友五", UserRole.MEMBER);
        Long adminId = idOf("admin.a5@example.com");

        mvc.perform(post("/admin/users/" + idOf("admin.a5.friend@example.com") + "/password").session(admin).with(csrf())
                .param("password", "brand-new-pass").param("passwordConfirm", "brand-new-pass"))
                .andExpect(flash().attribute("message", "已重設密碼"));
        login("admin.a5.friend@example.com", "brand-new-pass");
        // 兩次密碼不一致(或沒填確認)就不會重設
        mvc.perform(post("/admin/users/" + idOf("admin.a5.friend@example.com") + "/password").session(admin).with(csrf())
                .param("password", "another-pass-1").param("passwordConfirm", "another-pass-2"))
                .andExpect(flash().attribute("error", "兩次輸入的密碼不一致"));
        mvc.perform(post("/admin/users/" + idOf("admin.a5.friend@example.com") + "/password").session(admin).with(csrf())
                .param("password", "another-pass-1")).andExpect(flash().attribute("error", "兩次輸入的密碼不一致"));
        login("admin.a5.friend@example.com", "brand-new-pass");

        mvc.perform(post("/admin/users/" + adminId + "/role").session(admin).with(csrf()).param("role", "MEMBER"))
                .andExpect(flash().attribute("error", "不能變更自己的層級"));
        mvc.perform(post("/admin/users/" + adminId + "/enabled").session(admin).with(csrf()).param("enabled", "false"))
                .andExpect(flash().attribute("error", "不能停用自己"));
        assertThat(users.findById(adminId).orElseThrow().getRole()).isEqualTo(UserRole.ADMIN);
    }

    @Test
    void demotedAdminLosesAccessImmediately() throws Exception {
        MockHttpSession first = account("admin.a6@example.com", "管理員六", UserRole.ADMIN);
        MockHttpSession second = account("admin.a6.second@example.com", "管理員六之二", UserRole.ADMIN);
        mvc.perform(post("/admin/users/" + idOf("admin.a6.second@example.com") + "/role").session(first).with(csrf())
                .param("role", "CREATOR"));
        mvc.perform(get("/admin/users").session(second)).andExpect(status().isNotFound());
    }
}
