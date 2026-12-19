package app.itinerary.push;

import app.itinerary.user.AppUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/** 一個使用者的一個裝置(瀏覽器)的推播訂閱。 */
@Entity
@Table(name = "push_subscription")
public class PushSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private AppUser user;

    /** 推播服務給這個瀏覽器的專屬網址;我們要把訊息 POST 到這裡。 */
    @Column(nullable = false, length = 4000)
    private String endpoint;

    @Column(name = "endpoint_hash", nullable = false, unique = true)
    private String endpointHash;

    /** 瀏覽器的公鑰(base64url),加密用。 */
    @Column(nullable = false)
    private String p256dh;

    /** 這個訂閱的驗證密碼(base64url),加密用。 */
    @Column(nullable = false)
    private String auth;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected PushSubscription() {
    }

    public PushSubscription(AppUser user, String endpoint, String endpointHash, String p256dh, String auth) {
        this.user = user;
        this.endpoint = endpoint;
        this.endpointHash = endpointHash;
        this.p256dh = p256dh;
        this.auth = auth;
    }

    public Long getId() { return id; }
    public AppUser getUser() { return user; }
    public void setUser(AppUser user) { this.user = user; }
    public String getEndpoint() { return endpoint; }
    public String getEndpointHash() { return endpointHash; }
    public String getP256dh() { return p256dh; }
    public void setP256dh(String p256dh) { this.p256dh = p256dh; }
    public String getAuth() { return auth; }
    public void setAuth(String auth) { this.auth = auth; }
    public Instant getCreatedAt() { return createdAt; }
}
