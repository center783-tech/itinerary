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

    /** 管理員雙重驗證(TOTP)的密鑰(Base32);沒啟用時是 null。 */
    @Column(name = "totp_secret", length = 64)
    private String totpSecret;

    @Column(name = "totp_enabled", nullable = false)
    private boolean totpEnabled;

    /** 最後一次成功驗證的時間步,同一步的驗證碼不能再用(防重放)。 */
    @Column(name = "totp_last_step")
    private Long totpLastStep;

    @Column(name = "totp_failed_count", nullable = false)
    private int totpFailedCount;

    @Column(name = "totp_locked_until")
    private Instant totpLockedUntil;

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

    public String getTotpSecret() { return totpSecret; }
    public boolean isTotpEnabled() { return totpEnabled; }
    public Long getTotpLastStep() { return totpLastStep; }
    public void setTotpLastStep(Long totpLastStep) { this.totpLastStep = totpLastStep; }
    public Instant getTotpLockedUntil() { return totpLockedUntil; }

    public void enableTotp(String secret, long firstStep) {
        this.totpSecret = secret;
        this.totpEnabled = true;
        this.totpLastStep = firstStep;
        resetTotpFailures();
    }

    public void clearTotp() {
        this.totpSecret = null;
        this.totpEnabled = false;
        this.totpLastStep = null;
        resetTotpFailures();
    }

    public void resetTotpFailures() {
        this.totpFailedCount = 0;
        this.totpLockedUntil = null;
    }

    /** 記一次失敗;累積到上限就鎖到 {@code lockUntil} 並把次數歸零,回傳是否剛好被鎖住。 */
    public boolean recordTotpFailure(int maxFailures, Instant lockUntil) {
        this.totpFailedCount++;
        if (this.totpFailedCount >= maxFailures) {
            this.totpLockedUntil = lockUntil;
            this.totpFailedCount = 0;
            return true;
        }
        return false;
    }
}
