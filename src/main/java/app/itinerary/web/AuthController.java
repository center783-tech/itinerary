package app.itinerary.web;

import app.itinerary.user.EmailAlreadyUsedException;
import app.itinerary.user.UserService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class AuthController {

    private final UserService userService;
    private final ObjectProvider<ClientRegistrationRepository> clientRegistrations;

    public AuthController(UserService userService, ObjectProvider<ClientRegistrationRepository> clientRegistrations) {
        this.userService = userService;
        this.clientRegistrations = clientRegistrations;
    }

    @ModelAttribute("googleEnabled")
    boolean googleEnabled() {
        return clientRegistrations.getIfAvailable() != null;
    }

    @GetMapping("/login")
    String login() {
        return "login";
    }

    @GetMapping("/register")
    String registerForm(Model model) {
        model.addAttribute("form", new RegistrationForm());
        return "register";
    }

    @PostMapping("/register")
    String register(@Valid @ModelAttribute("form") RegistrationForm form, BindingResult result) {
        if (result.hasErrors()) {
            return "register";
        }
        try {
            userService.register(form.getEmail(), form.getPassword(), form.getDisplayName());
        } catch (EmailAlreadyUsedException e) {
            result.rejectValue("email", "duplicate", "這個 Email 已經註冊過");
            return "register";
        }
        return "redirect:/login?registered";
    }
}
