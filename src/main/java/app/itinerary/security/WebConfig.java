package app.itinerary.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AccountStatusInterceptor accountStatus;

    public WebConfig(AccountStatusInterceptor accountStatus) {
        this.accountStatus = accountStatus;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(accountStatus).excludePathPatterns("/login", "/admin/login", "/css/**", "/icons/**", "/js/**");
    }
}
