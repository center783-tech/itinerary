package app.itinerary.push;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 真正連到推播服務(Google、Mozilla、Apple…)送出加密後的訊息。 */
@Component
public class HttpPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(HttpPushSender.class);
    private static final Duration VAPID_LIFETIME = Duration.ofHours(12); // 規格上限是 24 小時

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER) // 不跟著轉址,避免被導到允許清單以外的地方
            .build();

    private final VapidKeys vapid;
    private final PushEndpointPolicy policy;
    private final Clock clock;
    private final String subject;

    public HttpPushSender(VapidKeys vapid, PushEndpointPolicy policy, Clock clock,
                          @Value("${itinerary.push.subject}") String subject) {
        this.vapid = vapid;
        this.policy = policy;
        this.clock = clock;
        this.subject = subject;
    }

    @Override
    public Result send(PushSubscription subscription, String payloadJson) {
        URI uri;
        byte[] body;
        String jwt;
        try {
            uri = policy.check(subscription.getEndpoint()); // 送出前再檢查一次,資料庫裡的舊資料也不例外
            body = WebPushCrypto.encrypt(payloadJson.getBytes(StandardCharsets.UTF_8),
                    WebPushCrypto.decodeBase64(subscription.getP256dh()),
                    WebPushCrypto.decodeBase64(subscription.getAuth()));
            jwt = WebPushCrypto.vapidJwt(uri.getScheme() + "://" + uri.getAuthority(), subject,
                    clock.instant().plus(VAPID_LIFETIME).getEpochSecond(), vapid.privateKey());
        } catch (IllegalArgumentException e) {
            // 網址不被允許或金鑰壞掉:這個訂閱永遠送不出去,當作失效。
            log.warn("推播訂閱 {} 無法使用,將移除:{}", subscription.getId(), e.getMessage());
            return Result.GONE;
        }

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "vapid t=" + jwt + ", k=" + vapid.publicKey())
                .header("Content-Encoding", "aes128gcm")
                .header("Content-Type", "application/octet-stream")
                .header("TTL", "3600") // 裝置離線時,推播服務最多替我們保留一小時;提醒過了就沒意義
                .header("Urgency", "normal")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        try {
            int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status >= 200 && status < 300) {
                return Result.OK;
            }
            if (status == 404 || status == 410) {
                return Result.GONE; // 推播服務明確表示這個訂閱已經不存在
            }
            log.warn("推播服務回應 {}({})", status, uri.getHost());
            return Result.FAILED;
        } catch (IOException e) {
            log.warn("推播送出失敗({}):{}", uri.getHost(), e.getMessage());
            return Result.FAILED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.FAILED;
        }
    }
}
