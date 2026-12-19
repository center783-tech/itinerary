package app.itinerary;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import app.itinerary.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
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
class AuthFlowTest {

    @Autowired MockMvc mvc;
    @Autowired UserService accountService;
    @Autowired JdbcTemplate jdbc;

    @Test
    void homeRequiresLogin() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void loginPageHidesGoogleButtonWhenNotConfigured() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("/oauth2/authorization/google"))));
    }

    @Test
    void thereIsNoRegistrationPage() throws Exception {
        mvc.perform(get("/register"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
        mvc.perform(post("/register").with(csrf())
                        .param("displayName", "x").param("email", "x@example.com").param("password", "correct-horse"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
        mvc.perform(get("/login"))
                .andExpect(content().string(not(containsString("/register"))))
                .andExpect(content().string(containsString("帳號由管理者建立")));
    }

    @Test
    void accountCreatedBySqlCanLogInAndGetsPersonalCalendar() throws Exception {
        // 和 DEPLOY.md 教的一樣:直接 INSERT,密碼是沒有 {bcrypt} 前綴的 $2y$ 雜湊(htpasswd 的格式)。
        String hash = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2Y, 10).encode("correct-horse");
        jdbc.update("INSERT INTO app_user (email, password_hash, display_name, email_verified, created_at) "
                + "VALUES (?, ?, ?, TRUE, CURRENT_TIMESTAMP(6))", "sql.made@example.com", hash, "小明");

        MvcResult login = mvc.perform(post("/login").with(csrf())
                        .param("email", "sql.made@example.com")
                        .param("password", "correct-horse"))
                .andExpect(authenticated())
                .andExpect(redirectedUrl("/"))
                .andReturn();

        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("小明")));
        Integer calendars = jdbc.queryForObject(
                "SELECT COUNT(*) FROM calendar c JOIN app_user u ON u.id = c.owner_id "
                        + "WHERE u.email = ? AND c.is_personal = TRUE", Integer.class, "sql.made@example.com");
        org.assertj.core.api.Assertions.assertThat(calendars).isEqualTo(1);
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        TestAccounts.create(accountService, "wrong.pw@example.com", "Wrong");

        mvc.perform(post("/login").with(csrf())
                        .param("email", "wrong.pw@example.com")
                        .param("password", "nope-nope"))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?error"));
    }
}
