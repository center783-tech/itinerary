package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.CalendarRole;
import app.itinerary.calendar.CalendarService;
import app.itinerary.user.AppUser;
import app.itinerary.user.EmailAlreadyUsedException;
import app.itinerary.user.UserService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class UserServiceTest {

    @Autowired UserService userService;
    @Autowired CalendarService calendarService;
    @Autowired PasswordEncoder passwordEncoder;

    @Test
    void registerCreatesPersonalCalendarOwnedByTheUser() {
        AppUser user = userService.register(" Amy@Example.com ", "secret-pass", "Amy");

        assertThat(user.getEmail()).isEqualTo("amy@example.com");
        assertThat(passwordEncoder.matches("secret-pass", user.getPasswordHash())).isTrue();

        List<CalendarMember> list = calendarService.calendarList(user.getId());
        assertThat(list).hasSize(1);
        assertThat(list.getFirst().getRole()).isEqualTo(CalendarRole.OWNER);
        assertThat(list.getFirst().getCalendar().isPersonal()).isTrue();
        assertThat(list.getFirst().getCalendar().getName()).isEqualTo("Amy");
    }

    @Test
    void registerRejectsDuplicateEmailIgnoringCase() {
        userService.register("bob@example.com", "secret-pass", "Bob");

        assertThatThrownBy(() -> userService.register("BOB@example.com", "other-pass", "Bob 2"))
                .isInstanceOf(EmailAlreadyUsedException.class);
    }

    @Test
    void googleSignInLinksExistingAccountWithSameVerifiedEmail() {
        AppUser existing = userService.register("cat@example.com", "secret-pass", "Cat");

        AppUser viaGoogle = userService.findOrCreateFromGoogle("google-123", "cat@example.com", "Cat G", true);

        assertThat(viaGoogle.getId()).isEqualTo(existing.getId());
        assertThat(viaGoogle.getGoogleSubject()).isEqualTo("google-123");
        assertThat(calendarService.calendarList(existing.getId())).hasSize(1);
    }

    @Test
    void googleSignInDoesNotLinkUnverifiedEmail() {
        userService.register("dan@example.com", "secret-pass", "Dan");

        assertThatThrownBy(() -> userService.findOrCreateFromGoogle("google-456", "dan@example.com", "Dan", false))
                .isInstanceOf(EmailAlreadyUsedException.class);
    }

    @Test
    void firstGoogleSignInCreatesAccountAndPersonalCalendar() {
        AppUser user = userService.findOrCreateFromGoogle("google-789", "eve@example.com", "Eve", true);
        AppUser again = userService.findOrCreateFromGoogle("google-789", "eve@example.com", "Eve", true);

        assertThat(again.getId()).isEqualTo(user.getId());
        assertThat(user.getPasswordHash()).isNull();
        assertThat(calendarService.calendarList(user.getId())).hasSize(1);
    }
}
