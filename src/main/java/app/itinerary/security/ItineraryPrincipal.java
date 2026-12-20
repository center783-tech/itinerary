package app.itinerary.security;

import app.itinerary.user.AppUser;
import app.itinerary.user.UserRole;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * The signed-in user, whether they used a password or Google, so controllers
 * always get the same principal with the local user id.
 */
public class ItineraryPrincipal implements UserDetails, OidcUser {

    private final Long userId;
    private final String email;
    private final String displayName;
    private final String passwordHash;
    private final OidcUser oidcUser;
    private final UserRole role;
    private final boolean enabled;

    private ItineraryPrincipal(AppUser user, OidcUser oidcUser) {
        this.userId = user.getId();
        this.email = user.getEmail();
        this.displayName = user.getDisplayName();
        this.passwordHash = user.getPasswordHash();
        this.oidcUser = oidcUser;
        this.role = user.getRole();
        this.enabled = user.isEnabled();
    }

    public static ItineraryPrincipal forPassword(AppUser user) {
        return new ItineraryPrincipal(user, null);
    }

    public static ItineraryPrincipal forGoogle(AppUser user, OidcUser oidcUser) {
        return new ItineraryPrincipal(user, oidcUser);
    }

    public Long getUserId() { return userId; }
    public String getEmail() { return email; }
    public String getDisplayName() { return displayName; }
    /** 登入當下的層級,只拿來決定導覽列要不要顯示「帳號管理」;真正的權限檢查一律查資料庫。 */
    public UserRole getRole() { return role; }
    public boolean isAdmin() { return role == UserRole.ADMIN; }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        // 管理員只有 ROLE_ADMIN,沒有 ROLE_USER:一般網站(日曆、預約)不讓管理員進,後台不讓一般使用者進。
        if (isAdmin()) {
            return List.of(new SimpleGrantedAuthority("ROLE_ADMIN"));
        }
        return List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    /** 停用的帳號用密碼登入時,Spring Security 會拒絕。 */
    @Override
    public boolean isEnabled() { return enabled; }

    @Override
    public String getPassword() { return passwordHash; }

    @Override
    public String getUsername() { return email; }

    @Override
    public String getName() { return String.valueOf(userId); }

    @Override
    public Map<String, Object> getClaims() { return oidcUser == null ? Map.of() : oidcUser.getClaims(); }

    @Override
    public OidcUserInfo getUserInfo() { return oidcUser == null ? null : oidcUser.getUserInfo(); }

    @Override
    public OidcIdToken getIdToken() { return oidcUser == null ? null : oidcUser.getIdToken(); }

    @Override
    public Map<String, Object> getAttributes() { return getClaims(); }
}
