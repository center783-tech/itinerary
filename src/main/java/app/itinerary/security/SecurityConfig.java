package app.itinerary.security;

import app.itinerary.user.AppUserRepository;
import app.itinerary.user.UserService;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;

@Configuration
public class SecurityConfig {

    /** 管理員與一般使用者的登入各存在 session 的不同欄位,所以同一個瀏覽器可以同時登入兩邊。 */
    public static final String ADMIN_CONTEXT_KEY = "ADMIN_SECURITY_CONTEXT";
    public static final String USER_CONTEXT_KEY = HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

    /** 管理員登入狀態存放的位置;雙重驗證第二步通過時,也是用它把登入狀態寫進 session。 */
    public static HttpSessionSecurityContextRepository adminContextRepository() {
        HttpSessionSecurityContextRepository repository = new HttpSessionSecurityContextRepository();
        repository.setSpringSecurityContextKey(ADMIN_CONTEXT_KEY);
        return repository;
    }

    /**
     * 所有頁面共用的安全標頭。CSP 目前仍允許行內 script/style(模板裡有 onclick、行內 script),
     * 但已經擋掉外部載入、被別的網站嵌入(frame-ancestors)、改 base 網址、表單送到別的網站。
     * 之後把行內程式搬進 /js 檔,就能拿掉 'unsafe-inline'。
     */
    private static Customizer<HeadersConfigurer<HttpSecurity>> securityHeaders() {
        return headers -> headers
                .contentSecurityPolicy(csp -> csp.policyDirectives(String.join("; ",
                        "default-src 'self'",
                        "script-src 'self' 'unsafe-inline'",
                        "style-src 'self' 'unsafe-inline'",
                        "img-src 'self' data:",
                        "connect-src 'self'",
                        "manifest-src 'self'",
                        "worker-src 'self'",
                        "object-src 'none'",
                        "base-uri 'self'",
                        "form-action 'self'",
                        "frame-ancestors 'none'")))
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.SAME_ORIGIN))
                .permissionsPolicyHeader(permissions -> permissions.policy("camera=(), microphone=(), geolocation=(), payment=()"));
    }

    /** 登出只拿掉自己那一邊的登入欄位,不作廢整個 session。 */
    private static LogoutHandler removeFromSession(String key) {
        return (request, response, authentication) -> {
            var session = request.getSession(false);
            if (session != null) {
                session.removeAttribute(key);
            }
        };
    }

    /**
     * 新密碼存成 {@code {bcrypt}$2a$...}。管理者用 SQL 新增帳號時,也可以直接貼上沒有
     * {@code {bcrypt}} 前綴的 BCrypt 雜湊(例如 htpasswd 產生的 {@code $2y$...}),一樣能登入。
     */
    @Bean
    PasswordEncoder passwordEncoder() {
        DelegatingPasswordEncoder encoder =
                (DelegatingPasswordEncoder) PasswordEncoderFactories.createDelegatingPasswordEncoder();
        encoder.setDefaultPasswordEncoderForMatches(new BCryptPasswordEncoder());
        return encoder;
    }

    /**
     * 管理員後台(/admin/**):獨立的登入頁、獨立的帳號查詢(只認管理員)、沒有 Google 登入。
     * 登入狀態存在 session 的另一個欄位({@link #ADMIN_CONTEXT_KEY}),和一般網站的登入互不影響:
     * 同一個瀏覽器可以同時以管理員與一般使用者登入,各自登出也只登出自己那一邊。
     */
    @Bean
    @Order(1)
    SecurityFilterChain adminSecurityFilterChain(HttpSecurity http, AppUserRepository users,
                                                 PasswordEncoder passwordEncoder, Clock clock,
                                                 @Value("${itinerary.admin.require-two-factor:true}") boolean requireTwoFactor)
            throws Exception {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(PasswordUserDetailsService.forAdmins(users));
        provider.setPasswordEncoder(passwordEncoder);
        HttpSessionSecurityContextRepository adminContext = adminContextRepository();
        http
                .securityMatcher("/admin/**")
                .headers(securityHeaders())
                .securityContext(context -> context.securityContextRepository(adminContext))
                .authenticationProvider(provider)
                .authorizeHttpRequests(auth -> auth
                        // 第二步驗證頁:要先有密碼通過的 session 才進得去(AdminTwoFactorController 自己檢查)。
                        .requestMatchers("/admin/login", "/admin/login/2fa").permitAll()
                        .anyRequest().hasRole("ADMIN"))
                .formLogin(form -> form
                        .loginPage("/admin/login")
                        .loginProcessingUrl("/admin/login")
                        .usernameParameter("email")
                        // 啟用雙重驗證的管理員,密碼通過後先到第二步,見 AdminLoginSuccessHandler。
                        .successHandler(new AdminLoginSuccessHandler(users, clock, requireTwoFactor))
                        .failureUrl("/admin/login?error")
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/admin/logout")
                        .logoutSuccessUrl("/admin/login?logout")
                        // 不能把整個 session 作廢,否則同一瀏覽器上一般使用者的登入也一起被登出。
                        .invalidateHttpSession(false)
                        .addLogoutHandler(removeFromSession(ADMIN_CONTEXT_KEY))
                        .permitAll())
                // 登入過期後按登出(token 已失效):回登入頁,不顯示 403。見 LogoutCsrfHandler。
                .exceptionHandling(e -> e.defaultAccessDeniedHandlerFor(
                        new LogoutCsrfHandler("/admin/login?logout", "/admin/users"),
                        PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/admin/logout"))
                        // 只有一個對應時 Spring 會把它用在所有請求上,所以明確補上「其他照舊 403」。
                        .defaultAccessDeniedHandlerFor(new AccessDeniedHandlerImpl(), AnyRequestMatcher.INSTANCE));
        return http.build();
    }

    /** 一般網站:日曆、預約、設定。管理員的登入不在這邊的 session 欄位裡,所以管理員在這裡等於沒登入。 */
    @Bean
    @Order(2)
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            ObjectProvider<ClientRegistrationRepository> clientRegistrations,
                                            ObjectProvider<UserService> userService,
                                            AppUserRepository users,
                                            PasswordEncoder passwordEncoder,
                                            @Value("${itinerary.google-login.enabled:false}") boolean googleLogin)
            throws Exception {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(PasswordUserDetailsService.forUsers(users));
        provider.setPasswordEncoder(passwordEncoder);
        http
                .headers(securityHeaders())
                .authenticationProvider(provider)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/login", "/css/**", "/favicon.ico", "/error").permitAll()
                        // 預約頁 /book/** 與 /booked/** 需要登入:每個帳號的預約數有上限,要知道是誰在預約。
                        // ICS 訂閱:行事曆軟體不會登入,靠網址裡猜不到的代號。
                        .requestMatchers("/ics/**").permitAll()
                        // PWA:瀏覽器抓網站清單、Service Worker 與圖示時不會帶登入資訊,而且這些都不含個人資料。
                        .requestMatchers("/manifest.json", "/sw.js", "/offline.html", "/icons/**", "/js/**").permitAll()
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginPage("/login")
                        .usernameParameter("email")
                        .defaultSuccessUrl("/", true)
                        .permitAll())
                .logout(logout -> logout
                        .logoutSuccessUrl("/login?logout")
                        .invalidateHttpSession(false)
                        .addLogoutHandler(removeFromSession(USER_CONTEXT_KEY))
                        .permitAll())
                .exceptionHandling(e -> e.defaultAccessDeniedHandlerFor(
                        new LogoutCsrfHandler("/login?logout", "/"),
                        PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/logout"))
                        // 只有一個對應時 Spring 會把它用在所有請求上,所以明確補上「其他照舊 403」。
                        .defaultAccessDeniedHandlerFor(new AccessDeniedHandlerImpl(), AnyRequestMatcher.INSTANCE));

        // Google 登入要「開關打開」而且有設定 Google 用戶端 ID 才啟用。開關預設關閉:憑證可以留在 .env,
        // 關閉時 /oauth2/** 與 /login/oauth2/** 都不存在(等於沒登入,會被導回登入頁)。
        if (googleLogin && clientRegistrations.getIfAvailable() != null) {
            http.oauth2Login(oauth -> oauth
                    .loginPage("/login")
                    .defaultSuccessUrl("/", true)
                    .failureUrl("/login?googleError")
                    // Google 只能登入管理者已建立的帳號,見 GoogleOidcUserService。
                    .userInfoEndpoint(info -> info.oidcUserService(new GoogleOidcUserService(userService.getObject()))));
        }
        return http.build();
    }
}
