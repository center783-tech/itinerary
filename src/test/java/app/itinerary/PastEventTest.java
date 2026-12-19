package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.calendar.CalendarService;
import app.itinerary.calendar.EventCommand;
import app.itinerary.calendar.EventRepository;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.Event;
import app.itinerary.calendar.RecurrenceFreq;
import app.itinerary.user.AppUser;
import app.itinerary.user.UserService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** "Now" is fixed at 2030-06-15 10:30 Taipei (02:30 UTC). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
@Import(PastEventTest.FixedClock.class)
class PastEventTest {

    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final LocalDate TODAY = LocalDate.of(2030, 6, 15);

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2030-06-15T02:30:00Z"), ZoneId.of("UTC"));
        }
    }

    @Autowired UserService userService;
    @Autowired CalendarService calendarService;
    @Autowired EventService eventService;
    @Autowired EventRepository events;

    private Long calendarOf(AppUser user) {
        return calendarService.calendarList(user.getId()).getFirst().getCalendar().getId();
    }

    private EventCommand timed(Long calendarId, LocalDate day, LocalTime start, LocalTime end) {
        return new EventCommand(calendarId, "活動", null, null, false, day, start, day, end,
                RecurrenceFreq.NONE, 1, null);
    }

    private EventCommand allDay(Long calendarId, LocalDate day) {
        return new EventCommand(calendarId, "全天", null, null, true, day, null, day, null,
                RecurrenceFreq.NONE, 1, null);
    }

    @Test
    void cannotCreateAnEventOnAPastDay() {
        AppUser user = userService.register("past1@example.com", "secret-pass", "Past1");

        assertThatThrownBy(() -> eventService.create(user.getId(),
                timed(calendarOf(user), TODAY.minusDays(1), LocalTime.of(15, 0), LocalTime.of(16, 0))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("過去");
    }

    @Test
    void cannotCreateAnEventEarlierToday() {
        AppUser user = userService.register("past2@example.com", "secret-pass", "Past2");

        assertThatThrownBy(() -> eventService.create(user.getId(),
                timed(calendarOf(user), TODAY, LocalTime.of(9, 0), LocalTime.of(10, 0))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void canCreateAnEventLaterTodayOrStartingRightNow() {
        AppUser user = userService.register("past3@example.com", "secret-pass", "Past3");
        Long calendarId = calendarOf(user);

        assertThat(eventService.create(user.getId(), timed(calendarId, TODAY, LocalTime.of(11, 0), LocalTime.of(12, 0)))).isNotNull();
        assertThat(eventService.create(user.getId(), timed(calendarId, TODAY, LocalTime.of(10, 30), LocalTime.of(11, 0)))).isNotNull();
    }

    @Test
    void allDayEventsMayStartTodayButNotYesterday() {
        AppUser user = userService.register("past4@example.com", "secret-pass", "Past4");
        Long calendarId = calendarOf(user);

        assertThat(eventService.create(user.getId(), allDay(calendarId, TODAY))).isNotNull();
        assertThatThrownBy(() -> eventService.create(user.getId(), allDay(calendarId, TODAY.minusDays(1))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void existingPastEventsCanStillBeEditedAndDeleted() {
        AppUser user = userService.register("past6@example.com", "secret-pass", "Past6");
        Long calendarId = calendarOf(user);
        Event old = new Event(calendarService.calendarList(user.getId()).getFirst().getCalendar(), user);
        old.setTitle("舊活動");
        old.setTimeZone("Asia/Taipei");
        old.setStartAt(TODAY.minusDays(10).atTime(9, 0).atZone(TAIPEI).toInstant());
        old.setEndAt(TODAY.minusDays(10).atTime(10, 0).atZone(TAIPEI).toInstant());
        events.save(old);

        eventService.update(old.getId(), user.getId(),
                timed(calendarId, TODAY.minusDays(10), LocalTime.of(9, 0), LocalTime.of(11, 0)));
        assertThat(events.findById(old.getId()).orElseThrow().getEndAt())
                .isEqualTo(TODAY.minusDays(10).atTime(11, 0).atZone(TAIPEI).toInstant());

        eventService.delete(old.getId(), user.getId());
        assertThat(events.findById(old.getId())).isEmpty();
    }
}
