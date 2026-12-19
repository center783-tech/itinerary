package app.itinerary.web;

import app.itinerary.calendar.CalendarService;
import app.itinerary.security.ItineraryPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {

    private final CalendarService calendarService;

    public HomeController(CalendarService calendarService) {
        this.calendarService = calendarService;
    }

    @GetMapping("/")
    String home(@AuthenticationPrincipal ItineraryPrincipal principal, Model model) {
        model.addAttribute("me", principal);
        model.addAttribute("calendars", calendarService.calendarList(principal.getUserId()));
        return "index";
    }
}
