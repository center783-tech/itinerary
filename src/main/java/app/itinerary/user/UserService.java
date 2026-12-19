package app.itinerary.user;

import app.itinerary.calendar.CalendarService;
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

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
