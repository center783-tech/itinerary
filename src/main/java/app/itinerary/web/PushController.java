package app.itinerary.web;

import app.itinerary.push.PushService;
import app.itinerary.push.VapidKeys;
import app.itinerary.security.ItineraryPrincipal;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 瀏覽器端(push.js)用的推播訂閱介面。都需要登入,POST 需要帶 CSRF 憑證。 */
@RestController
@RequestMapping("/push")
public class PushController {

    /** 瀏覽器的 PushSubscription.toJSON() 長相。 */
    public record SubscribeRequest(String endpoint, Keys keys) {
        public record Keys(String p256dh, String auth) {
        }
    }

    public record UnsubscribeRequest(String endpoint) {
    }

    private final PushService push;
    private final VapidKeys vapid;

    public PushController(PushService push, VapidKeys vapid) {
        this.push = push;
        this.vapid = vapid;
    }

    /** 瀏覽器訂閱時要帶的 applicationServerKey。 */
    @GetMapping(value = "/public-key", produces = MediaType.TEXT_PLAIN_VALUE)
    String publicKey() {
        return vapid.publicKey();
    }

    @PostMapping("/subscribe")
    ResponseEntity<Map<String, Object>> subscribe(@AuthenticationPrincipal ItineraryPrincipal principal,
                                                  @RequestBody SubscribeRequest request) {
        if (request == null || request.keys() == null) {
            return bad("缺少訂閱資料");
        }
        try {
            push.subscribe(principal.getUserId(), request.endpoint(), request.keys().p256dh(), request.keys().auth());
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (IllegalArgumentException e) {
            return bad(e.getMessage());
        }
    }

    @PostMapping("/unsubscribe")
    Map<String, Object> unsubscribe(@AuthenticationPrincipal ItineraryPrincipal principal,
                                    @RequestBody UnsubscribeRequest request) {
        push.unsubscribe(principal.getUserId(), request.endpoint());
        return Map.of("ok", true);
    }

    /** 傳一則測試通知到自己所有已訂閱的裝置,讓使用者確認設定成功。 */
    @PostMapping("/test")
    Map<String, Object> test(@AuthenticationPrincipal ItineraryPrincipal principal) {
        int delivered = push.notify(principal.getUserId(), new PushService.Message(
                "Itinerary 測試通知", "看到這則通知,表示提醒設定成功了。", "/settings", "test"));
        return Map.of("ok", true, "delivered", delivered);
    }

    private static ResponseEntity<Map<String, Object>> bad(String message) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("ok", false, "error", message));
    }
}