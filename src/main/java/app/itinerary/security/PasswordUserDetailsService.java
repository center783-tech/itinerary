package app.itinerary.security;

import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
import app.itinerary.user.UserRole;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * 登入時依 Email 找帳號。一般登入頁(/login)只認非管理員、管理員登入頁(/admin/login)只認管理員,
 * 兩邊各用一個實例(見 {@link SecurityConfig}),不是 Spring bean,避免被自動套用到另一條。
 */
public class PasswordUserDetailsService implements UserDetailsService {

    private final AppUserRepository users;
    private final boolean adminsOnly;

    private PasswordUserDetailsService(AppUserRepository users, boolean adminsOnly) {
        this.users = users;
        this.adminsOnly = adminsOnly;
    }

    public static PasswordUserDetailsService forUsers(AppUserRepository users) {
        return new PasswordUserDetailsService(users, false);
    }

    public static PasswordUserDetailsService forAdmins(AppUserRepository users) {
        return new PasswordUserDetailsService(users, true);
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        return users.findByEmailIgnoreCase(email.trim())
                .filter(user -> user.getPasswordHash() != null)
                .filter(user -> (user.getRole() == UserRole.ADMIN) == adminsOnly)
                .map(ItineraryPrincipal::forPassword)
                .orElseThrow(() -> new UsernameNotFoundException("No password account for this email"));
    }
}
