package app.itinerary.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    /** Null for accounts that only sign in with Google. */
    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "time_zone", nullable = false)
    private String timeZone = "Asia/Taipei";

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "google_subject", unique = true)
    private String googleSubject;

    /** ICS 訂閱連結的私密代號;還沒產生過就是 null。 */
    @Column(name = "ics_token")
    private String icsToken;

    /** 活動開始前幾分鐘推播提醒;0 代表不提醒。 */
    @Column(name = "reminder_minutes", nullable = false)
    private int reminderMinutes = 10;

    /** 介面主題色(#rrggbb);null 代表預設。 */
    @Column(name = "theme_accent", length = 7)
    private String themeAccent;

    /** 明暗模式:system / light / dark。 */
    @Column(name = "theme_mode", nullable = false, length = 6)
    private String themeMode = "system";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private UserRole role = UserRole.MEMBER;

    /** 停用的帳號不能登入,已登入的下一個請求就會被登出。 */
    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected AppUser() {
    }

    public AppUser(String email, String displayName) {
        this.email = email;
        this.displayName = displayName;
    }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getTimeZone() { return timeZone; }
    public void setTimeZone(String timeZone) { this.timeZone = timeZone; }
    public boolean isEmailVerified() { return emailVerified; }
    public void setEmailVerified(boolean emailVerified) { this.emailVerified = emailVerified; }
    public void setEmail(String email) { this.email = email; }
    public String getGoogleSubject() { return googleSubject; }
    public void setGoogleSubject(String googleSubject) { this.googleSubject = googleSubject; }
    public String getIcsToken() { return icsToken; }
    public void setIcsToken(String icsToken) { this.icsToken = icsToken; }
    public int getReminderMinutes() { return reminderMinutes; }
    public void setReminderMinutes(int reminderMinutes) { this.reminderMinutes = reminderMinutes; }
    public String getThemeAccent() { return themeAccent; }
    public String getThemeMode() { return themeMode; }
    public void setTheme(Theme theme) {
        this.themeAccent = theme.accent();
        this.themeMode = theme.mode();
    }
    public UserRole getRole() { return role; }
    public void setRole(UserRole role) { this.role = role; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Instant getCreatedAt() { return createdAt; }
}
