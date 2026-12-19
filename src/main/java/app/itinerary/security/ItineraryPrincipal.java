package app.itinerary.security;

import app.itinerary.user.AppUser;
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

    private static final List<GrantedAuthority> AUTHORITIES = List.of(new SimpleGrantedAuthority("ROLE_USER"));

    private final Long userId;
    private final String email;
    private final String displayName;
    private final String passwordHash;
    private final OidcUser oidcUser;

    private ItineraryPrincipal(AppUser user, OidcUser oidcUser) {
        this.userId = user.getId();
        this.email = user.getEmail();
        this.displayName = user.getDisplayName();
        this.passwordHash = user.getPasswordHash();
        this.oidcUser = oidcUser;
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

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() { return AUTHORITIES; }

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
