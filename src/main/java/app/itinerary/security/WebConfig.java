package app.itinerary.security;

import app.itinerary.user.AppUserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AccountStatusInterceptor accountStatus;
    private final AppUserRepository users;
    private final boolean requireTwoFactor;

    public WebConfig(AccountStatusInterceptor accountStatus, AppUserRepository users,
                     @Value("${itinerary.admin.require-two-factor:true}") boolean requireTwoFactor) {
        this.accountStatus = accountStatus;
        this.users = users;
        this.requireTwoFactor = requireTwoFactor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(accountStatus).excludePathPatterns("/login", "/admin/login", "/css/**", "/icons/**", "/js/**");
        if (requireTwoFactor) {
            registry.addInterceptor(new AdminTwoFactorGate(users)).addPathPatterns("/admin/**")
                    .excludePathPatterns("/admin/login", "/admin/login/2fa", "/admin/security", "/admin/security/**",
                            "/admin/logout");
        }
    }
}
