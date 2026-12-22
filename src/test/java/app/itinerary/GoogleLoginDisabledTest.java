package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Google 憑證還在(.env 沒刪),但開關 itinerary.google-login.enabled 沒打開(預設):
 * 登入頁不能有 Google 按鈕,後端的 Google 登入路徑也要停用。
 */
@SpringBootTest(properties = {
        "spring.security.oauth2.client.registration.google.client-id=test-client",
        "spring.security.oauth2.client.registration.google.client-secret=test-secret",
        "spring.security.oauth2.client.registration.google.scope=openid,profile,email"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GoogleLoginDisabledTest {

    @Autowired MockMvc mvc;

    @Test
    void loginPageHasNoGoogleButtonButStillHasThePasswordForm() throws Exception {
        String body = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("/oauth2/authorization/google").doesNotContain("使用 Google 帳號登入")
                .contains("密碼");
    }

    @Test
    void googleAuthorizationIsNotAvailable() throws Exception {
        // 沒有 oauth2 登入過濾器,這個網址只是一般需要登入的頁面:被導回登入頁,不會導去 Google
        mvc.perform(get("/oauth2/authorization/google")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void googleCallbackIsNotAvailable() throws Exception {
        mvc.perform(get("/login/oauth2/code/google").param("code", "x").param("state", "y"))
                .andExpect(redirectedUrl("/login"));
    }
}
