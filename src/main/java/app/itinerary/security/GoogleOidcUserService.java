package app.itinerary.security;

import app.itinerary.user.AppUser;
import app.itinerary.user.AccountNotProvisionedException;
import app.itinerary.user.UserService;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/** 把 Google 登入對應到管理者已建立的帳號;沒有帳號就拒絕登入。 */
public class GoogleOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private final OAuth2UserService<OidcUserRequest, OidcUser> delegate;
    private final UserService userService;

    public GoogleOidcUserService(UserService userService) {
        this(new OidcUserService(), userService);
    }

    GoogleOidcUserService(OAuth2UserService<OidcUserRequest, OidcUser> delegate, UserService userService) {
        this.delegate = delegate;
        this.userService = userService;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest request) {
        OidcUser google = delegate.loadUser(request);
        if (google.getEmail() == null) {
            throw new OAuth2AuthenticationException(new OAuth2Error("missing_email", "Google did not share an email", null));
        }
        try {
            AppUser user = userService.findForGoogle(
                    google.getSubject(),
                    google.getEmail(),
                    Boolean.TRUE.equals(google.getEmailVerified()));
            return ItineraryPrincipal.forGoogle(user, google);
        } catch (AccountNotProvisionedException e) {
            throw new OAuth2AuthenticationException(new OAuth2Error("account_not_found", e.getMessage(), null));
        }
    }
}
