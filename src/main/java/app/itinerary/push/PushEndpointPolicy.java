package app.itinerary.push;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 推播訂閱的 endpoint 是使用者的瀏覽器送來的網址,而我們的伺服器之後會主動去 POST 它。
 * 如果不限制,有人可以訂閱一個內部網址(例如 http://localhost、雲端的中繼資料位址),
 * 讓伺服器替他去連內部服務(SSRF)。所以只接受 https,而且主機必須是已知的推播服務。
 * 要用其他推播服務(例如自架的 UnifiedPush)時,用環境變數 PUSH_ALLOWED_HOSTS 加上去。
 */
@Component
public class PushEndpointPolicy {

    private final List<String> allowedHosts;

    public PushEndpointPolicy(@Value("${itinerary.push.allowed-hosts}") List<String> allowedHosts) {
        this.allowedHosts = allowedHosts.stream().map(h -> h.trim().toLowerCase(Locale.ROOT)).filter(h -> !h.isEmpty()).toList();
    }

    /** @throws IllegalArgumentException 不是 https、不是合法網址,或主機不在允許清單裡 */
    public URI check(String endpoint) {
        URI uri;
        try {
            uri = new URI(endpoint == null ? "" : endpoint.trim());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("推播網址格式不正確");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("推播網址必須是 https");
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        // 比對「完全相同」或「是它的子網域」(前面要有一個點,避免 evilfcm.googleapis.com.example 這類混淆)。
        boolean allowed = allowedHosts.stream().anyMatch(h -> host.equals(h) || host.endsWith("." + h));
        if (!allowed) {
            throw new IllegalArgumentException("不支援這個推播服務");
        }
        return uri;
    }
}
