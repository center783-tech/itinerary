package app.itinerary.web;

import app.itinerary.security.ItineraryPrincipal;
import app.itinerary.user.Theme;
import app.itinerary.user.UserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** 每一頁都帶上目前登入者的介面顏色,{@code layout :: head} 會把它輸出成 CSS。沒登入就用預設。 */
@ControllerAdvice
class ThemeAdvice {

    private final UserService users;

    ThemeAdvice(UserService users) {
        this.users = users;
    }

    @ModelAttribute("theme")
    Theme theme(@AuthenticationPrincipal ItineraryPrincipal me) {
        return me == null ? Theme.DEFAULT : users.theme(me.getUserId());
    }
}
