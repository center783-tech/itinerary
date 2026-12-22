package app.itinerary;

import static org.hamcrest.Matchers.containsString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "itinerary.google-login.enabled=true",
        "spring.security.oauth2.client.registration.google.client-id=test-client",
        "spring.security.oauth2.client.registration.google.client-secret=test-secret",
        "spring.security.oauth2.client.registration.google.scope=openid,profile,email"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GoogleLoginConfigTest {

    @Autowired MockMvc mvc;
    @Autowired UserService users;

    @Test
    void loginPageShowsGoogleButtonWhenConfigured() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/oauth2/authorization/google")));
    }

    @Test
    void googleAuthorizationRedirectsToGoogle() throws Exception {
        mvc.perform(get("/oauth2/authorization/google"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", containsString("accounts.google.com")));
    }

    @Test
    void adminPasswordLabelKeepsGoogleHintWhenLoginIsEnabled() throws Exception {
        TestAccounts.create(users, "google-admin@example.com", "Google 管理員", UserRole.ADMIN);
        MvcResult login = mvc.perform(post("/admin/login")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .param("email", "google-admin@example.com")
                        .param("password", "correct-horse"))
                .andReturn();
        assertThat(login.getResponse().getRedirectedUrl()).isEqualTo("/admin/users");

        String body = mvc.perform(get("/admin/users").session((MockHttpSession)
                        login.getRequest().getSession(false)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("密碼(只用 Google 登入就留空)");
    }
}
