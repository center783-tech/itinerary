package app.itinerary.security;

import app.itinerary.user.AppUserRepository;
import app.itinerary.user.UserService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    /** 管理員與一般使用者的登入各存在 session 的不同欄位,所以同一個瀏覽器可以同時登入兩邊。 */
    public static final String ADMIN_CONTEXT_KEY = "ADMIN_SECURITY_CONTEXT";
    public static final String USER_CONTEXT_KEY = HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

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
                                                 PasswordEncoder passwordEncoder) throws Exception {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(PasswordUserDetailsService.forAdmins(users));
        provider.setPasswordEncoder(passwordEncoder);
        HttpSessionSecurityContextRepository adminContext = new HttpSessionSecurityContextRepository();
        adminContext.setSpringSecurityContextKey(ADMIN_CONTEXT_KEY);
        http
                .securityMatcher("/admin/**")
                .securityContext(context -> context.securityContextRepository(adminContext))
                .authenticationProvider(provider)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/admin/login").permitAll()
                        .anyRequest().hasRole("ADMIN"))
                .formLogin(form -> form
                        .loginPage("/admin/login")
                        .loginProcessingUrl("/admin/login")
                        .usernameParameter("email")
                        .defaultSuccessUrl("/admin/users", true)
                        .failureUrl("/admin/login?error")
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/admin/logout")
                        .logoutSuccessUrl("/admin/login?logout")
                        // 不能把整個 session 作廢,否則同一瀏覽器上一般使用者的登入也一起被登出。
                        .invalidateHttpSession(false)
                        .addLogoutHandler(removeFromSession(ADMIN_CONTEXT_KEY))
                        .permitAll());
        return http.build();
    }

    /** 一般網站:日曆、預約、設定。管理員的登入不在這邊的 session 欄位裡,所以管理員在這裡等於沒登入。 */
    @Bean
    @Order(2)
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            ObjectProvider<ClientRegistrationRepository> clientRegistrations,
                                            ObjectProvider<UserService> userService,
                                            AppUserRepository users,
                                            PasswordEncoder passwordEncoder) throws Exception {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(PasswordUserDetailsService.forUsers(users));
        provider.setPasswordEncoder(passwordEncoder);
        http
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
                        .permitAll());

        // Google sign-in is turned on only when a Google client id is configured.
        if (clientRegistrations.getIfAvailable() != null) {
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
