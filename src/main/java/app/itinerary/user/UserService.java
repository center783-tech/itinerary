package app.itinerary.user;

import app.itinerary.calendar.CalendarService;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final AppUserRepository users;
    private final CalendarService calendars;
    private final PasswordEncoder passwordEncoder;

    public UserService(AppUserRepository users, CalendarService calendars, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.calendars = calendars;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * 建立 Email + 密碼帳號與它的個人行事曆。網站上沒有註冊頁,正式環境由管理者用 SQL 新增帳號;
     * 這個方法給測試與日後的管理工具使用。
     */
    @Transactional
    public AppUser register(String email, String rawPassword, String displayName) {
        return register(email, rawPassword, displayName, UserRole.MEMBER);
    }

    /** 同上,並指定層級。{@code rawPassword} 為 null 代表只用 Google 登入。 */
    @Transactional
    public AppUser register(String email, String rawPassword, String displayName, UserRole role) {
        String normalized = normalizeEmail(email);
        if (users.existsByEmailIgnoreCase(normalized)) {
            throw new EmailAlreadyUsedException(normalized);
        }
        AppUser user = new AppUser(normalized, displayName.trim());
        user.setPasswordHash(rawPassword == null ? null : passwordEncoder.encode(rawPassword));
        user.setRole(role);
        users.save(user);
        if (role != UserRole.ADMIN) {
            calendars.createPersonalCalendar(user);
        }
        return user;
    }

    /**
     * 找出 Google 登入對應的帳號。只認管理者已建立的帳號:先用 Google 帳號代號找,
     * 找不到再用「Google 已驗證的 Email」找並綁定;都找不到就拒絕,不會自動開新帳號。
     *
     * @throws AccountNotProvisionedException 沒有對應的帳號,或 Google 的 Email 未驗證
     */
    @Transactional
    public AppUser findForGoogle(String subject, String email, boolean emailVerified) {
        var bySubject = users.findByGoogleSubject(subject);
        if (bySubject.isPresent()) {
            return enabledOrReject(bySubject.get());
        }
        if (!emailVerified) {
            // 未驗證的 Email 可能不是本人的,不能拿來綁定別人的帳號。
            throw new AccountNotProvisionedException(email);
        }
        AppUser existing = users.findByEmailIgnoreCase(normalizeEmail(email))
                .orElseThrow(() -> new AccountNotProvisionedException(email));
        enabledOrReject(existing);
        existing.setGoogleSubject(subject);
        existing.setEmailVerified(true);
        return existing;
    }

    private static AppUser enabledOrReject(AppUser user) {
        // 管理員只能從 /admin/login 用密碼登入,不能走 Google。
        if (!user.isEnabled() || user.getRole() == UserRole.ADMIN) {
            throw new AccountNotProvisionedException(user.getEmail());
        }
        return user;
    }

    /** 帳號還能不能用(存在且沒有被停用)。每個請求檢查一次,見 {@code AccountStatusInterceptor}。 */
    @Transactional(readOnly = true)
    public boolean isActive(Long userId) {
        return users.findById(userId).map(AppUser::isEnabled).orElse(false);
    }

    /** 目前的層級(以資料庫為準,不用登入當下記住的)。 */
    @Transactional(readOnly = true)
    public UserRole role(Long userId) {
        return users.findById(userId).map(AppUser::getRole).orElse(UserRole.MEMBER);
    }

    /** 登入成功時呼叫:管理者用 SQL 新增的帳號還沒有個人行事曆,第一次登入時補建。 */
    @Transactional
    public void ensurePersonalCalendar(Long userId) {
        users.findById(userId).filter(u -> u.getRole() != UserRole.ADMIN).ifPresent(calendars::ensurePersonalCalendar);
    }

    /** ICS 訂閱連結的代號;第一次用到時才產生。 */
    @Transactional
    public String icsToken(Long userId) {
        AppUser user = users.findById(userId).orElseThrow();
        if (user.getIcsToken() == null) {
            user.setIcsToken(newToken());
        }
        return user.getIcsToken();
    }

    /** 重設代號:舊的訂閱連結立刻失效(連結外流時用)。 */
    @Transactional
    public String regenerateIcsToken(Long userId) {
        AppUser user = users.findById(userId).orElseThrow();
        user.setIcsToken(newToken());
        return user.getIcsToken();
    }

    /**
     * 使用者自己改密碼:一定要先答對舊密碼(管理員在後台重設則不需要舊密碼,見 AccountAdminService)。
     * 只用 Google 登入的帳號沒有密碼,沒有舊密碼可比對,所以不能自己設定,要請管理員重設。
     *
     * @throws IllegalArgumentException 舊密碼不對、新密碼不合規定、或帳號沒有密碼
     */
    @Transactional
    public void changePassword(Long userId, String oldPassword, String newPassword) {
        AppUser user = users.findById(userId).orElseThrow();
        if (user.getPasswordHash() == null) {
            throw new IllegalArgumentException("這個帳號只用 Google 登入,沒有密碼可以更改;需要密碼請找管理員設定");
        }
        if (oldPassword == null || !passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            throw new IllegalArgumentException("目前的密碼不正確");
        }
        String checked = AccountAdminService.checkedPassword(newPassword);
        if (checked.equals(oldPassword)) {
            throw new IllegalArgumentException("新密碼不能和目前的密碼一樣");
        }
        user.setPasswordHash(passwordEncoder.encode(checked));
    }

    @Transactional(readOnly = true)
    public Theme theme(Long userId) {
        return users.findById(userId)
                .map(u -> new Theme(u.getThemeAccent(), u.getThemeMode()))
                .orElse(Theme.DEFAULT);
    }

    /** @throws IllegalArgumentException 顏色或模式不合法(不信任表單送來的值) */
    @Transactional
    public void updateTheme(Long userId, String accent, String mode) {
        Theme theme = Theme.of(accent, mode);
        users.findById(userId).orElseThrow().setTheme(theme);
    }

    /** 提醒時間可選的分鐘數;0 是不提醒。 */
    public static final List<Integer> REMINDER_CHOICES = List.of(0, 5, 10, 15, 30, 60, 120, 1440);

    @Transactional(readOnly = true)
    public int reminderMinutes(Long userId) {
        return users.findById(userId).orElseThrow().getReminderMinutes();
    }

    /** @throws IllegalArgumentException 不是可選的分鐘數(不信任表單送來的數字) */
    @Transactional
    public void updateReminderMinutes(Long userId, int minutes) {
        if (!REMINDER_CHOICES.contains(minutes)) {
            throw new IllegalArgumentException("不支援的提醒時間");
        }
        users.findById(userId).orElseThrow().setReminderMinutes(minutes);
    }

    /** 24 個隨機位元組轉成 32 個網址安全字元,猜不到。 */
    private static String newToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
