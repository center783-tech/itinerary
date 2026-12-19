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
class AuthFlowTest {

    @Autowired MockMvc mvc;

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
    void registerThenLoginShowsPersonalCalendar() throws Exception {
        mvc.perform(post("/register").with(csrf())
                        .param("displayName", "小明")
                        .param("email", "ming.flow@example.com")
                        .param("password", "correct-horse"))
                .andExpect(redirectedUrl("/login?registered"));

        MvcResult login = mvc.perform(post("/login").with(csrf())
                        .param("email", "ming.flow@example.com")
                        .param("password", "correct-horse"))
                .andExpect(authenticated())
                .andExpect(redirectedUrl("/"))
                .andReturn();

        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("小明")))
                .andExpect(content().string(containsString("個人")));
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        mvc.perform(post("/register").with(csrf())
                .param("displayName", "Wrong")
                .param("email", "wrong.pw@example.com")
                .param("password", "correct-horse"));

        mvc.perform(post("/login").with(csrf())
                        .param("email", "wrong.pw@example.com")
                        .param("password", "nope-nope"))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void registerShowsValidationErrors() throws Exception {
        mvc.perform(post("/register").with(csrf())
                        .param("displayName", "")
                        .param("email", "not-an-email")
                        .param("password", "short"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Email 格式不正確")))
                .andExpect(content().string(containsString("密碼需 8 到 72 個字元")));
    }
}
