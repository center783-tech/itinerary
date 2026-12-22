package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.itinerary.user.UserService;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 登入頁的「記住帳號」:只在瀏覽器記 Email(localStorage),預設不勾;
 * 伺服器完全不知道這件事,不做保持登入,也沒有 remember-me 權杖。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RememberAccountTest {

    private static final Pattern CHECKBOX = Pattern.compile("<input[^>]*id=\"remember-email\"[^>]*>");

    @Autowired MockMvc mvc;
    @Autowired UserService accounts;

    private String page(String url) throws Exception {
        return mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void assertRememberCheckbox(String html, String scope) {
        var matcher = CHECKBOX.matcher(html);
        assertThat(matcher.find()).as("有記住帳號的勾選框").isTrue();
        String tag = matcher.group();
        assertThat(tag).contains("type=\"checkbox\"").contains("data-scope=\"" + scope + "\"")
                .as("預設不勾").doesNotContain("checked")
                .as("沒有 name,所以不會被送到伺服器").doesNotContain("name=");
        assertThat(html).contains("記住帳號").contains("/js/remember-email.js");
    }

    @Test
    void theUserLoginPageOffersAnUncheckedRememberAccountBox() throws Exception {
        assertRememberCheckbox(page("/login"), "user");
    }

    @Test
    void theAdminLoginPageOffersItToo() throws Exception {
        assertRememberCheckbox(page("/admin/login"), "admin");
    }

    @Test
    void theSecondStepPageIsUnchanged() throws Exception {
        // 雙重驗證第二步沒有帳號欄位,也沒有任何改動:沒有先通過密碼就只是導回登入頁
        mvc.perform(get("/admin/login/2fa")).andExpect(status().is3xxRedirection());
    }

    @Test
    void theScriptOnlyKeepsTheEmailInTheBrowser() throws Exception {
        String source = mvc.perform(get("/js/remember-email.js")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String js = source.replaceAll("(?m)//.*$", ""); // 註解裡會提到 remember-me,只檢查程式碼
        assertThat(js).contains("localStorage").contains("rememberedEmail")
                .doesNotContain("document.cookie").doesNotContain("remember-me")
                .doesNotContain("password.value");
    }

    @Test
    void signingInSetsNoRememberMeCookieAndStillNeedsThePassword() throws Exception {
        TestAccounts.create(accounts, "remember.a1@example.com", "記住帳號");

        MockHttpServletResponse ok = mvc.perform(post("/login").with(csrf()).param("email", "remember.a1@example.com")
                .param("password", "correct-horse").param("remember-me", "on")).andReturn().getResponse();
        assertThat(ok.getRedirectedUrl()).isEqualTo("/");
        assertThat(ok.getHeaders("Set-Cookie")).noneMatch(c -> c.toLowerCase().contains("remember"));

        // 只有帳號、沒有密碼的請求仍然登不進去
        MockHttpServletResponse noPassword = mvc.perform(post("/login").with(csrf())
                .param("email", "remember.a1@example.com").param("password", "")).andReturn().getResponse();
        assertThat(noPassword.getRedirectedUrl()).isEqualTo("/login?error");
    }
}
