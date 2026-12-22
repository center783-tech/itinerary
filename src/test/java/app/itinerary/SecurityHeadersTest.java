package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 一般網站與管理後台兩條安全設定鏈都要送出相同的安全標頭。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityHeadersTest {

    @Autowired MockMvc mvc;

    private void assertHardened(String url) throws Exception {
        MockHttpServletResponse response = mvc.perform(get(url)).andReturn().getResponse();
        String csp = response.getHeader("Content-Security-Policy");
        assertThat(csp).as(url + " CSP").contains("default-src 'self'").contains("frame-ancestors 'none'")
                .contains("object-src 'none'").contains("base-uri 'self'").contains("form-action 'self'");
        assertThat(response.getHeader("Referrer-Policy")).as(url + " Referrer-Policy").isEqualTo("same-origin");
        assertThat(response.getHeader("Permissions-Policy")).as(url + " Permissions-Policy").contains("camera=()");
        assertThat(response.getHeader("X-Frame-Options")).as(url + " X-Frame-Options").isEqualTo("DENY");
        assertThat(response.getHeader("X-Content-Type-Options")).as(url + " nosniff").isEqualTo("nosniff");
    }

    @Test
    void theUserSiteSendsSecurityHeaders() throws Exception {
        assertHardened("/login");
    }

    @Test
    void theAdminSiteSendsSecurityHeaders() throws Exception {
        assertHardened("/admin/login");
    }
}
