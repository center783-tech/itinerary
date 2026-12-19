package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.push.PushEndpointPolicy;
import app.itinerary.push.PushSender;
import app.itinerary.push.PushService;
import app.itinerary.push.PushSubscriptionRepository;
import app.itinerary.push.VapidKeys;
import app.itinerary.push.WebPushCrypto;
import app.itinerary.user.AppUser;
import app.itinerary.user.UserService;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@Import(PushTestConfig.class)
class PushServiceTest {

    static final String FCM = "https://fcm.googleapis.com/fcm/send/abc123";

    @Autowired UserService users;
    @Autowired PushService push;
    @Autowired PushEndpointPolicy policy;
    @Autowired PushSubscriptionRepository subscriptions;
    @Autowired RecordingPushSender sender;
    @Autowired VapidKeys vapid;

    @BeforeEach
    void clear() {
        sender.reset();
    }

    static String validPublicKey() {
        return WebPushCrypto.base64(WebPushCrypto.encode((ECPublicKey) WebPushCrypto.generateKeyPair().getPublic()));
    }

    static String validAuth() {
        byte[] auth = new byte[16];
        new SecureRandom().nextBytes(auth);
        return WebPushCrypto.base64(auth);
    }

    private AppUser user(String name) {
        return users.register(name + "@push.example.com", "secret-pass", name);
    }

    @Test
    void onlyHttpsEndpointsOfKnownPushServicesAreAccepted() {
        for (String ok : List.of(
                FCM,
                "https://updates.push.services.mozilla.com/wpush/v2/xyz",
                "https://web.push.apple.com/QL3abc",
                "https://wns2-par02p.notify.windows.com/w/?token=abc")) {
            assertThat(policy.check(ok)).isNotNull();
        }
        for (String bad : List.of(
                "http://fcm.googleapis.com/fcm/send/abc",         // 不是 https
                "https://localhost/internal",                      // 內部位址
                "https://169.254.169.254/latest/meta-data",        // 雲端中繼資料位址
                "https://127.0.0.1:8080/",
                "https://evil.example.com/fcm.googleapis.com",     // 允許的網域只出現在路徑
                "https://fcm.googleapis.com.evil.example.com/x",   // 允許的網域只是前綴
                "https://evilfcm.googleapis.com.attacker.io/x",
                "https://user:pass@fcm.googleapis.com/x",          // 帶帳密
                "ftp://fcm.googleapis.com/x",
                "not a url",
                "")) {
            assertThatThrownBy(() -> policy.check(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void subscribingTwiceFromTheSameDeviceKeepsOneRow() {
        AppUser u = user("sub1");

        push.subscribe(u.getId(), FCM, validPublicKey(), validAuth());
        push.subscribe(u.getId(), FCM, validPublicKey(), validAuth());

        assertThat(push.count(u.getId())).isEqualTo(1);
    }

    @Test
    void aDeviceMovesToTheAccountThatSubscribedLast() {
        AppUser first = user("sub2a");
        AppUser second = user("sub2b");
        push.subscribe(first.getId(), FCM, validPublicKey(), validAuth());

        push.subscribe(second.getId(), FCM, validPublicKey(), validAuth());

        assertThat(push.count(first.getId())).isZero();
        assertThat(push.count(second.getId())).isEqualTo(1);
    }

    @Test
    void badKeysAndBadEndpointsAreRejected() {
        AppUser u = user("sub3");

        assertThatThrownBy(() -> push.subscribe(u.getId(), "https://localhost/x", validPublicKey(), validAuth()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> push.subscribe(u.getId(), FCM, "AAAA", validAuth()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("金鑰");
        assertThatThrownBy(() -> push.subscribe(u.getId(), FCM, validPublicKey(), "c2hvcnQ"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> push.subscribe(u.getId(), FCM, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(push.count(u.getId())).isZero();
    }

    @Test
    void youCannotUnsubscribeSomeoneElsesDevice() {
        AppUser owner = user("sub4a");
        AppUser other = user("sub4b");
        push.subscribe(owner.getId(), FCM, validPublicKey(), validAuth());

        push.unsubscribe(other.getId(), FCM);
        assertThat(push.count(owner.getId())).isEqualTo(1);

        push.unsubscribe(owner.getId(), FCM);
        assertThat(push.count(owner.getId())).isZero();
    }

    @Test
    void notifySendsTheJsonToEveryDeviceAndCountsSuccesses() {
        AppUser u = user("notify1");
        push.subscribe(u.getId(), FCM, validPublicKey(), validAuth());
        push.subscribe(u.getId(), "https://updates.push.services.mozilla.com/wpush/v2/zzz", validPublicKey(), validAuth());

        int delivered = push.notify(u.getId(), new PushService.Message("會議", "09:00 開始", "/events/5", "t1"));

        assertThat(delivered).isEqualTo(2);
        assertThat(sender.sent()).hasSize(2);
        assertThat(sender.sent().getFirst().payload())
                .isEqualTo("{\"title\":\"會議\",\"body\":\"09:00 開始\",\"url\":\"/events/5\",\"tag\":\"t1\"}");
    }

    @Test
    void goneSubscriptionsAreRemovedButFailedOnesAreKept() {
        AppUser u = user("notify2");
        push.subscribe(u.getId(), FCM, validPublicKey(), validAuth());

        sender.answer(PushSender.Result.FAILED); // 暫時失敗:保留,下次再試
        assertThat(push.notify(u.getId(), new PushService.Message("a", "b", "/", "t"))).isZero();
        assertThat(push.count(u.getId())).isEqualTo(1);

        sender.answer(PushSender.Result.GONE); // 使用者已關閉通知:刪掉
        assertThat(push.notify(u.getId(), new PushService.Message("a", "b", "/", "t"))).isZero();
        assertThat(push.count(u.getId())).isZero();
    }

    @Test
    void messagesWithQuotesAndNewlinesStayValidJson() {
        AppUser u = user("notify3");
        push.subscribe(u.getId(), FCM, validPublicKey(), validAuth());

        push.notify(u.getId(), new PushService.Message("他說「\"好\"」", "第一行\n第二行\\", "/", "t"));

        assertThat(sender.sent().getFirst().payload())
                .contains("\"title\":\"他說「\\\"好\\\"」\"")
                .contains("\"body\":\"第一行\\n第二行\\\\\"");
    }

    @Test
    void vapidKeysAreCreatedOnceAndTheTwoHalvesBelongTogether() throws Exception {
        String publicKey = vapid.publicKey();

        assertThat(publicKey).hasSize(87); // 65 位元組的 base64url,沒有補 =
        assertThat(WebPushCrypto.decodeBase64(publicKey)).hasSize(65);
        assertThat(vapid.publicKey()).isEqualTo(publicKey); // 之後每次都一樣

        // 公鑰與私鑰要是一對:用私鑰簽的 JWT,必須能用公鑰驗證。
        String jwt = WebPushCrypto.vapidJwt("https://fcm.googleapis.com", "mailto:a@example.com", 1_900_000_000L, vapid.privateKey());
        String[] parts = jwt.split("\\.");
        java.security.Signature verifier = java.security.Signature.getInstance("SHA256withECDSAinP1363Format");
        verifier.initVerify(WebPushCrypto.publicKey(WebPushCrypto.decodeBase64(publicKey)));
        verifier.update((parts[0] + "." + parts[1]).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertThat(verifier.verify(WebPushCrypto.decodeBase64(parts[2]))).isTrue();
    }
}