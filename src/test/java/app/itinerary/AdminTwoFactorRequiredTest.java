package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.itinerary.security.Totp;
import app.itinerary.user.AppUserRepository;
import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;
import app.itinerary.web.AdminSecurityController;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 強制模式(正式環境的預設):還沒啟用雙重驗證的管理員,只能使用安全設定頁。 */
@SpringBootTest(properties = "itinerary.admin.require-two-factor=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminTwoFactorRequiredTest {

    @Autowired MockMvc mvc;
    @Autowired UserService accounts;
    @Autowired AppUserRepository users;

    private MockHttpSession passwordLogin(String email, String expectedRedirect) throws Exception {
        MvcResult result = mvc.perform(post("/admin/login").with(csrf()).param("email", email)
                .param("password", "correct-horse")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo(expectedRedirect);
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    /** 建立管理員、登入、完成雙重驗證設定,回到「已啟用」的狀態。 */
    private MockHttpSession enrolledAdmin(String email) throws Exception {
        TestAccounts.create(accounts, email, "管理員", UserRole.ADMIN);
        MockHttpSession session = passwordLogin(email, "/admin/security");
        mvc.perform(get("/admin/security").session(session)).andExpect(status().isOk());
        String secret = (String) session.getAttribute(AdminSecurityController.SETUP_SECRET);
        mvc.perform(post("/admin/security/enable").session(session).with(csrf())
                .param("code", Totp.code(secret, Totp.stepAt(Instant.now())))).andExpect(redirectedUrl("/admin/security"));
        return session;
    }

    @Test
    void anAdminWithoutTwoFactorCanOnlyReachTheSetupPage() throws Exception {
        TestAccounts.create(accounts, "req.a1@example.com", "管理員", UserRole.ADMIN);
        MockHttpSession session = passwordLogin("req.a1@example.com", "/admin/security");

        mvc.perform(get("/admin/users").session(session)).andExpect(redirectedUrl("/admin/security"));
        mvc.perform(get("/admin").session(session)).andExpect(redirectedUrl("/admin/security"));
        // 介面設定頁也要先完成雙重驗證才能進(只有安全設定頁例外)
        mvc.perform(get("/admin/theme").session(session)).andExpect(redirectedUrl("/admin/security"));
        mvc.perform(post("/admin/theme").session(session).with(csrf()).param("accent", "#9333ea").param("mode", "light"))
                .andExpect(redirectedUrl("/admin/security"));
        mvc.perform(post("/admin/users").session(session).with(csrf()).param("email", "x@example.com")
                .param("displayName", "x").param("role", "MEMBER")).andExpect(redirectedUrl("/admin/security"));
        mvc.perform(get("/admin/security").session(session)).andExpect(status().isOk());
    }

    @Test
    void finishingTheSetupOpensTheBackOffice() throws Exception {
        MockHttpSession session = enrolledAdmin("req.b1@example.com");
        mvc.perform(get("/admin/users").session(session)).andExpect(status().isOk());
    }

    @Test
    void anAdminWithoutTwoFactorCanStillLogOut() throws Exception {
        TestAccounts.create(accounts, "req.c1@example.com", "管理員", UserRole.ADMIN);
        MockHttpSession session = passwordLogin("req.c1@example.com", "/admin/security");
        mvc.perform(post("/admin/logout").session(session).with(csrf())).andExpect(redirectedUrl("/admin/login?logout"));
    }

    @Test
    void aResetAdminIsSentBackToTheSetupOnTheNextRequest() throws Exception {
        MockHttpSession victim = enrolledAdmin("req.d1@example.com");
        MockHttpSession other = enrolledAdmin("req.d2@example.com");
        mvc.perform(get("/admin/users").session(victim)).andExpect(status().isOk());

        Long victimId = users.findByEmailIgnoreCase("req.d1@example.com").orElseThrow().getId();
        mvc.perform(post("/admin/users/" + victimId + "/totp-reset").session(other).with(csrf()))
                .andExpect(redirectedUrl("/admin/users"));

        mvc.perform(get("/admin/users").session(victim)).andExpect(redirectedUrl("/admin/security"));
    }

    @Test
    void ordinaryUsersAreNotAffected() throws Exception {
        TestAccounts.create(accounts, "req.e1@example.com", "一般使用者", UserRole.MEMBER);
        MvcResult result = mvc.perform(post("/login").with(csrf()).param("email", "req.e1@example.com")
                .param("password", "correct-horse")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/");
    }
}
