package app.itinerary.security;

import app.itinerary.user.AppUserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class PasswordUserDetailsService implements UserDetailsService {

    private final AppUserRepository users;

    public PasswordUserDetailsService(AppUserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        return users.findByEmailIgnoreCase(email.trim())
                .filter(user -> user.getPasswordHash() != null)
                .map(ItineraryPrincipal::forPassword)
                .orElseThrow(() -> new UsernameNotFoundException("No password account for this email"));
    }
}
