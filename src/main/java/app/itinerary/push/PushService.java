package app.itinerary.push;

import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 管理使用者的推播訂閱,並把訊息送給他們的所有裝置。 */
@Service
public class PushService {

    /** 一則通知;{@code url} 是使用者點通知後要開啟的頁面(站內路徑)。 */
    public record Message(String title, String body, String url, String tag) {

        String toJson() {
            return "{\"title\":" + WebPushCrypto.json(title) + ",\"body\":" + WebPushCrypto.json(body)
                    + ",\"url\":" + WebPushCrypto.json(url) + ",\"tag\":" + WebPushCrypto.json(tag) + "}";
        }
    }

    private final PushSubscriptionRepository subscriptions;
    private final AppUserRepository users;
    private final PushEndpointPolicy policy;
    private final PushSender sender;

    public PushService(PushSubscriptionRepository subscriptions, AppUserRepository users,
                       PushEndpointPolicy policy, PushSender sender) {
        this.subscriptions = subscriptions;
        this.users = users;
        this.policy = policy;
        this.sender = sender;
    }

    /**
     * 登記這個裝置的訂閱。同一個裝置重複送來(例如重新整理頁面)只會更新,不會變成兩筆;
     * 如果這個裝置之前登記在別的帳號底下(換帳號登入同一個瀏覽器),就改記到現在的帳號。
     *
     * @throws IllegalArgumentException 網址不被允許,或金鑰格式不正確
     */
    @Transactional
    public void subscribe(Long userId, String endpoint, String p256dh, String auth) {
        policy.check(endpoint);
        validateKeys(p256dh, auth);
        AppUser user = users.findById(userId).orElseThrow();
        String hash = hash(endpoint);
        PushSubscription existing = subscriptions.findByEndpointHash(hash).orElse(null);
        if (existing == null) {
            subscriptions.save(new PushSubscription(user, endpoint, hash, p256dh, auth));
        } else {
            existing.setUser(user);
            existing.setP256dh(p256dh);
            existing.setAuth(auth);
        }
    }

    /** 只能取消自己的訂閱;別人的訂閱網址即使被猜到也刪不掉。 */
    @Transactional
    public void unsubscribe(Long userId, String endpoint) {
        subscriptions.findByEndpointHash(hash(endpoint))
                .filter(s -> s.getUser().getId().equals(userId))
                .ifPresent(subscriptions::delete);
    }

    @Transactional(readOnly = true)
    public long count(Long userId) {
        return subscriptions.countByUserId(userId);
    }

    /**
     * 送給這個使用者的所有裝置,傳回成功的數量。失效的訂閱(使用者已關閉通知)順便清掉。
     * 刻意不開資料庫交易:送出會等網路,不該一直占著資料庫連線。
     */
    public int notify(Long userId, Message message) {
        List<PushSubscription> targets = subscriptions.findByUserId(userId);
        String json = message.toJson();
        int delivered = 0;
        for (PushSubscription subscription : targets) {
            PushSender.Result result = sender.send(subscription, json);
            if (result == PushSender.Result.OK) {
                delivered++;
            } else if (result == PushSender.Result.GONE) {
                subscriptions.delete(subscription);
            }
        }
        return delivered;
    }

    private static void validateKeys(String p256dh, String auth) {
        try {
            WebPushCrypto.publicKey(WebPushCrypto.decodeBase64(p256dh == null ? "" : p256dh));
            if (WebPushCrypto.decodeBase64(auth == null ? "" : auth).length != 16) {
                throw new IllegalArgumentException("驗證密碼長度不正確");
            }
        } catch (IllegalArgumentException e) {
            // Base64 解碼失敗也是 IllegalArgumentException,統一成一個訊息。
            throw new IllegalArgumentException("推播金鑰格式不正確");
        }
    }

    private static String hash(String endpoint) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(endpoint.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
