package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.CalendarRole;
import app.itinerary.calendar.CalendarService;
import app.itinerary.user.AccountNotProvisionedException;
import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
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
    @Autowired AppUserRepository users;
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

        AppUser viaGoogle = userService.findForGoogle("google-123", "Cat@Example.com", true);
        AppUser again = userService.findForGoogle("google-123", "cat@example.com", true);

        assertThat(viaGoogle.getId()).isEqualTo(existing.getId());
        assertThat(again.getId()).isEqualTo(existing.getId());
        assertThat(viaGoogle.getGoogleSubject()).isEqualTo("google-123");
        assertThat(calendarService.calendarList(existing.getId())).hasSize(1);
    }

    @Test
    void googleSignInDoesNotLinkUnverifiedEmail() {
        userService.register("dan@example.com", "secret-pass", "Dan");

        assertThatThrownBy(() -> userService.findForGoogle("google-456", "dan@example.com", false))
                .isInstanceOf(AccountNotProvisionedException.class);
    }

    @Test
    void googleSignInWithoutAccountIsRejected() {
        assertThatThrownBy(() -> userService.findForGoogle("google-789", "stranger@example.com", true))
                .isInstanceOf(AccountNotProvisionedException.class);
        assertThat(users.findByEmailIgnoreCase("stranger@example.com")).isEmpty();
    }

    @Test
    void ensurePersonalCalendarCreatesOnlyOnce() {
        AppUser user = userService.register("fay@example.com", "secret-pass", "Fay");

        userService.ensurePersonalCalendar(user.getId());

        assertThat(calendarService.calendarList(user.getId())).hasSize(1);
    }
}
