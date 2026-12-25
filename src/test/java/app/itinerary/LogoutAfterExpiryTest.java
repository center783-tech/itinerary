package app.itinerary;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 頁面開太久、登入已過期時,session 裡的 CSRF token 也跟著不見了;這時按「登出」送出的是舊 token。
 * 要回到登入頁,而不是 403 錯誤頁。CSRF 防護照舊:token 不對時不會真的登出還在登入中的人。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LogoutAfterExpiryTest {

    @Autowired MockMvc mvc;
    @Autowired UserService accountService;

    private MockHttpSession login(String loginUrl, String email) throws Exception {
        return (MockHttpSession) mvc.perform(post(loginUrl).with(csrf())
                        .param("email", email).param("password", "correct-horse"))
                .andReturn().getRequest().getSession(false);
    }

    @Test
    void loggingOutWithAnExpiredSessionGoesBackToTheLoginPage() throws Exception {
        // 沒有 session(已過期)+ 舊頁面上的 token
        mvc.perform(post("/logout").with(csrf().useInvalidToken())).andExpect(redirectedUrl("/login?logout"));
        mvc.perform(post("/logout")).andExpect(redirectedUrl("/login?logout"));
        mvc.perform(post("/admin/logout").with(csrf().useInvalidToken()))
                .andExpect(redirectedUrl("/admin/login?logout"));
        mvc.perform(post("/admin/logout")).andExpect(redirectedUrl("/admin/login?logout"));
    }

    @Test
    void aWrongTokenDoesNotSignOutSomeoneWhoIsStillSignedIn() throws Exception {
        TestAccounts.create(accountService, "logout.user@example.com", "使用者", UserRole.MEMBER);
        TestAccounts.create(accountService, "logout.admin@example.com", "管理員", UserRole.ADMIN);
        MockHttpSession user = login("/login", "logout.user@example.com");

        // 例如在另一個分頁重新登入過,這個分頁的 token 就舊了:回到首頁拿新的頁面,但沒有被登出。
        mvc.perform(post("/logout").session(user).with(csrf().useInvalidToken())).andExpect(redirectedUrl("/"));
        mvc.perform(get("/").session(user)).andExpect(status().isOk());
        mvc.perform(post("/logout").session(user).with(csrf())).andExpect(redirectedUrl("/login?logout"));

        MockHttpSession admin = login("/admin/login", "logout.admin@example.com");
        mvc.perform(post("/admin/logout").session(admin).with(csrf().useInvalidToken()))
                .andExpect(redirectedUrl("/admin/users"));
        mvc.perform(get("/admin/users").session(admin)).andExpect(status().isOk());
    }

    @Test
    void otherRequestsWithABadTokenAreStillRefused() throws Exception {
        TestAccounts.create(accountService, "logout.other@example.com", "其他", UserRole.MEMBER);
        MockHttpSession user = login("/login", "logout.other@example.com");
        mvc.perform(post("/settings/reminder").session(user).with(csrf().useInvalidToken()).param("minutes", "10"))
                .andExpect(status().isForbidden());

        TestAccounts.create(accountService, "logout.other.admin@example.com", "管理員二", UserRole.ADMIN);
        MockHttpSession admin = login("/admin/login", "logout.other.admin@example.com");
        mvc.perform(post("/admin/users").session(admin).with(csrf().useInvalidToken())
                        .param("email", "x@example.com").param("displayName", "x").param("password", "member-pass")
                        .param("role", "MEMBER"))
                .andExpect(status().isForbidden());
    }
}
