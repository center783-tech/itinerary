package app.itinerary.security;

import app.itinerary.user.UserService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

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

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            ObjectProvider<ClientRegistrationRepository> clientRegistrations,
                                            ObjectProvider<UserService> userService) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/login", "/css/**", "/favicon.ico", "/error").permitAll()
                        // 公開預約頁:任何知道網址的人都能預約,不需要帳號。管理畫面在 /booking,仍需登入。
                        .requestMatchers("/book/**", "/booked/**").permitAll()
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
