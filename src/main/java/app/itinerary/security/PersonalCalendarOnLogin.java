package app.itinerary.security;

import app.itinerary.user.UserService;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;

/** 每次登入成功(密碼或 Google)都確認使用者有個人行事曆;管理者用 SQL 新增的帳號靠這裡補建。 */
@Component
class PersonalCalendarOnLogin {

    private final UserService userService;

    PersonalCalendarOnLogin(UserService userService) {
        this.userService = userService;
    }

    @EventListener
    void onLogin(AuthenticationSuccessEvent event) {
        if (event.getAuthentication().getPrincipal() instanceof ItineraryPrincipal principal && !principal.isAdmin()) {
            userService.ensurePersonalCalendar(principal.getUserId());
        }
    }
}
