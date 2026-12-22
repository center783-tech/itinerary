package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.itinerary.security.Totp;
import app.itinerary.user.AppUserRepository;
import app.itinerary.user.TotpService;
import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;
import app.itinerary.web.AdminSecurityController;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 管理員雙重驗證:啟用、登入第二步、重放、復原碼、鎖定、重設與關閉。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminTwoFactorTest {

    @Autowired MockMvc mvc;
    @Autowired UserService accounts;
    @Autowired AppUserRepository users;

    private record Enabled(String secret, List<String> recoveryCodes, MockHttpSession session) {}

    /** 密碼登入,回傳登入請求的 session 與導向的網址。 */
    private MvcResult passwordLogin(String email) throws Exception {
        return mvc.perform(post("/admin/login").with(csrf()).param("email", email).param("password", "correct-horse"))
                .andReturn();
    }

    private MockHttpSession plainLogin(String email) throws Exception {
        MvcResult result = passwordLogin(email);
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/admin/users");
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @SuppressWarnings("unchecked")
    private Enabled enable(String email) throws Exception {
        TestAccounts.create(accounts, email, "管理員", UserRole.ADMIN);
        MockHttpSession session = plainLogin(email);
        mvc.perform(get("/admin/security").session(session)).andExpect(status().isOk());
        String secret = (String) session.getAttribute(AdminSecurityController.SETUP_SECRET);
        MvcResult result = mvc.perform(post("/admin/security/enable").session(session).with(csrf())
                        .param("code", Totp.code(secret, Totp.stepAt(Instant.now()))))
                .andExpect(redirectedUrl("/admin/security")).andReturn();
        return new Enabled(secret, (List<String>) result.getFlashMap().get("recoveryCodes"), session);
    }

    /** 密碼通過、停在第二步的 session。 */
    private MockHttpSession awaitingSecondStep(String email) throws Exception {
        MvcResult result = passwordLogin(email);
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/admin/login/2fa");
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    /** 比啟用時用掉的那一步新的一組驗證碼(重放保護不允許再用同一步)。 */
    private static String freshCode(String secret) {
        return Totp.code(secret, Totp.stepAt(Instant.now()) + 1);
    }

    private MvcResult submit(MockHttpSession session, String code) throws Exception {
        return mvc.perform(post("/admin/login/2fa").session(session).with(csrf()).param("code", code)).andReturn();
    }

    @Test
    void enablingShowsRecoveryCodesOnceAndNeedsAValidFirstCode() throws Exception {
        TestAccounts.create(accounts, "tf.a1@example.com", "管理員", UserRole.ADMIN);
        MockHttpSession session = plainLogin("tf.a1@example.com");
        mvc.perform(get("/admin/security").session(session)).andExpect(status().isOk());

        mvc.perform(post("/admin/security/enable").session(session).with(csrf()).param("code", "000000"))
                .andExpect(redirectedUrl("/admin/security")).andExpect(flash().attributeExists("error"));
        assertThat(users.findByEmailIgnoreCase("tf.a1@example.com").orElseThrow().isTotpEnabled()).isFalse();

        Enabled enabled = enable("tf.a2@example.com");
        assertThat(enabled.recoveryCodes()).hasSize(TotpService.RECOVERY_CODES).allMatch(c -> c.matches("[A-Z2-9]{5}-[A-Z2-9]{5}"));
        assertThat(users.findByEmailIgnoreCase("tf.a2@example.com").orElseThrow().isTotpEnabled()).isTrue();
    }

    @Test
    void passwordAloneNoLongerGetsIntoTheBackOffice() throws Exception {
        Enabled enabled = enable("tf.b1@example.com");
        MockHttpSession pending = awaitingSecondStep("tf.b1@example.com");

        mvc.perform(get("/admin/users").session(pending)).andExpect(redirectedUrl("/admin/login"));
        mvc.perform(get("/admin/login/2fa").session(pending)).andExpect(status().isOk());

        assertThat(submit(pending, freshCode(enabled.secret())).getResponse().getRedirectedUrl()).isEqualTo("/admin/users");
        mvc.perform(get("/admin/users").session(pending)).andExpect(status().isOk());
    }

    @Test
    void secondStepPageNeedsAPasswordLoginFirst() throws Exception {
        mvc.perform(get("/admin/login/2fa")).andExpect(redirectedUrl("/admin/login"));
        mvc.perform(post("/admin/login/2fa").with(csrf()).param("code", "123456")).andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void wrongAndReplayedCodesAreRejected() throws Exception {
        Enabled enabled = enable("tf.c1@example.com");
        MockHttpSession pending = awaitingSecondStep("tf.c1@example.com");

        assertThat(submit(pending, "000000").getResponse().getRedirectedUrl()).isEqualTo("/admin/login/2fa?error");
        // 啟用時已經用掉目前這一步,同一組碼不能再登入一次
        assertThat(submit(pending, Totp.code(enabled.secret(), Totp.stepAt(Instant.now()))).getResponse().getRedirectedUrl())
                .isEqualTo("/admin/login/2fa?error");
        mvc.perform(get("/admin/users").session(pending)).andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void recoveryCodeWorksExactlyOnce() throws Exception {
        Enabled enabled = enable("tf.d1@example.com");
        String recovery = enabled.recoveryCodes().get(0);

        assertThat(submit(awaitingSecondStep("tf.d1@example.com"), recovery).getResponse().getRedirectedUrl())
                .isEqualTo("/admin/users");
        assertThat(submit(awaitingSecondStep("tf.d1@example.com"), recovery).getResponse().getRedirectedUrl())
                .isEqualTo("/admin/login/2fa?error");
        // 另一組沒用過的照樣可以用,小寫、沒有連字號也接受
        String other = enabled.recoveryCodes().get(1).replace("-", "").toLowerCase();
        assertThat(submit(awaitingSecondStep("tf.d1@example.com"), other).getResponse().getRedirectedUrl())
                .isEqualTo("/admin/users");
    }

    @Test
    void tooManyWrongCodesLockTheSecondStep() throws Exception {
        Enabled enabled = enable("tf.e1@example.com");
        MockHttpSession pending = awaitingSecondStep("tf.e1@example.com");

        for (int i = 1; i < TotpService.MAX_FAILURES; i++) {
            assertThat(submit(pending, "000000").getResponse().getRedirectedUrl()).isEqualTo("/admin/login/2fa?error");
        }
        assertThat(submit(pending, "000000").getResponse().getRedirectedUrl()).isEqualTo("/admin/login?locked");
        assertThat(users.findByEmailIgnoreCase("tf.e1@example.com").orElseThrow().getTotpLockedUntil()).isNotNull();

        // 鎖定期間換新的登入、輸入正確的碼也不行
        assertThat(submit(awaitingSecondStep("tf.e1@example.com"), freshCode(enabled.secret())).getResponse().getRedirectedUrl())
                .isEqualTo("/admin/login?locked");
    }

    @Test
    void anotherAdminCanResetButNobodyCanResetThemselves() throws Exception {
        enable("tf.f1@example.com");
        TestAccounts.create(accounts, "tf.f2@example.com", "管理員二", UserRole.ADMIN);
        MockHttpSession other = plainLogin("tf.f2@example.com");
        Long first = users.findByEmailIgnoreCase("tf.f1@example.com").orElseThrow().getId();
        Long second = users.findByEmailIgnoreCase("tf.f2@example.com").orElseThrow().getId();

        mvc.perform(post("/admin/users/" + second + "/totp-reset").session(other).with(csrf()))
                .andExpect(flash().attributeExists("error"));
        mvc.perform(post("/admin/users/" + first + "/totp-reset").session(other).with(csrf()))
                .andExpect(redirectedUrl("/admin/users")).andExpect(flash().attributeExists("message"));

        assertThat(users.findByEmailIgnoreCase("tf.f1@example.com").orElseThrow().isTotpEnabled()).isFalse();
        plainLogin("tf.f1@example.com");
    }

    @Test
    @SuppressWarnings("unchecked")
    void regeneratingRecoveryCodesNeedsThePasswordAndACodeAndRetiresTheOldOnes() throws Exception {
        Enabled enabled = enable("tf.g1@example.com");
        MockHttpSession session = enabled.session();

        mvc.perform(post("/admin/security/recovery-codes").session(session).with(csrf())
                        .param("password", "wrong-password").param("code", freshCode(enabled.secret())))
                .andExpect(flash().attributeExists("error"));
        mvc.perform(post("/admin/security/recovery-codes").session(session).with(csrf())
                        .param("password", "correct-horse").param("code", "000000"))
                .andExpect(flash().attributeExists("error"));

        MvcResult result = mvc.perform(post("/admin/security/recovery-codes").session(session).with(csrf())
                        .param("password", "correct-horse").param("code", freshCode(enabled.secret())))
                .andExpect(flash().attributeExists("message")).andReturn();
        List<String> fresh = (List<String>) result.getFlashMap().get("recoveryCodes");
        assertThat(fresh).hasSize(TotpService.RECOVERY_CODES).doesNotContainAnyElementsOf(enabled.recoveryCodes());

        assertThat(submit(awaitingSecondStep("tf.g1@example.com"), enabled.recoveryCodes().get(0)).getResponse()
                .getRedirectedUrl()).isEqualTo("/admin/login/2fa?error");
        assertThat(submit(awaitingSecondStep("tf.g1@example.com"), fresh.get(0)).getResponse().getRedirectedUrl())
                .isEqualTo("/admin/users");
    }

    @Test
    void ordinaryUsersAreNotAskedForASecondStep() throws Exception {
        TestAccounts.create(accounts, "tf.h1@example.com", "一般使用者", UserRole.MEMBER);
        MvcResult result = mvc.perform(post("/login").with(csrf()).param("email", "tf.h1@example.com")
                .param("password", "correct-horse")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/");
    }
}
