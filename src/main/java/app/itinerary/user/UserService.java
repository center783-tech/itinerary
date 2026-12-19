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

    /** Creates an email/password account together with its personal calendar. */
    @Transactional
    public AppUser register(String email, String rawPassword, String displayName) {
        String normalized = normalizeEmail(email);
        if (users.existsByEmailIgnoreCase(normalized)) {
            throw new EmailAlreadyUsedException(normalized);
        }
        AppUser user = new AppUser(normalized, displayName.trim());
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        users.save(user);
        calendars.createPersonalCalendar(user);
        return user;
    }

    /**
     * Finds the account for a Google sign-in. Links it to an existing account with the
     * same verified email, or creates a new account with its personal calendar.
     */
    @Transactional
    public AppUser findOrCreateFromGoogle(String subject, String email, String name, boolean emailVerified) {
        var bySubject = users.findByGoogleSubject(subject);
        if (bySubject.isPresent()) {
            return bySubject.get();
        }
        String normalized = normalizeEmail(email);
        if (emailVerified) {
            var byEmail = users.findByEmailIgnoreCase(normalized);
            if (byEmail.isPresent()) {
                AppUser existing = byEmail.get();
                existing.setGoogleSubject(subject);
                existing.setEmailVerified(true);
                return existing;
            }
        } else if (users.existsByEmailIgnoreCase(normalized)) {
            // Never attach an unverified Google email to someone else's account.
            throw new EmailAlreadyUsedException(normalized);
        }
        AppUser user = new AppUser(normalized, name == null || name.isBlank() ? normalized : name);
        user.setGoogleSubject(subject);
        user.setEmailVerified(emailVerified);
        users.save(user);
        calendars.createPersonalCalendar(user);
        return user;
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
