package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.calendar.Calendar;
import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.CalendarMemberRepository;
import app.itinerary.calendar.CalendarRepository;
import app.itinerary.calendar.CalendarRole;
import app.itinerary.calendar.CalendarService;
import app.itinerary.calendar.Event;
import app.itinerary.calendar.EventCommand;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.Occurrence;
import app.itinerary.calendar.RecurrenceFreq;
import app.itinerary.user.AppUser;
import app.itinerary.user.UserService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class EventServiceTest {

    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final LocalDate DAY = LocalDate.now(TAIPEI).plusDays(30);

    @Autowired UserService userService;
    @Autowired CalendarService calendarService;
    @Autowired CalendarRepository calendars;
    @Autowired CalendarMemberRepository members;
    @Autowired EventService eventService;

    private Long personalCalendarId(AppUser user) {
        return calendarService.calendarList(user.getId()).getFirst().getCalendar().getId();
    }

    private EventCommand meeting(Long calendarId, String title) {
        return new EventCommand(calendarId, title, null, null, false,
                DAY, LocalTime.of(9, 0), DAY, LocalTime.of(10, 30), RecurrenceFreq.NONE, 1, null);
    }

    @Test
    void createdEventShowsUpAtItsTime() {
        AppUser user = userService.register("evt1@example.com", "secret-pass", "Evt1");
        eventService.create(user.getId(), meeting(personalCalendarId(user), "晨會"));

        assertThat(eventService.occurrences(user.getId(), DAY, DAY)).singleElement().satisfies(o -> {
            assertThat(o.title()).isEqualTo("晨會");
            assertThat(o.start().toLocalTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(o.start().getZone()).isEqualTo(TAIPEI);
            assertThat(o.editable()).isTrue();
        });
    }

    @Test
    void weeklyEventAppearsEveryWeekButIsStoredOnce() {
        AppUser user = userService.register("evt2@example.com", "secret-pass", "Evt2");
        EventCommand weekly = new EventCommand(personalCalendarId(user), "週會", null, null, false,
                DAY, LocalTime.of(9, 0), DAY, LocalTime.of(10, 0), RecurrenceFreq.WEEKLY, 1, null);
        eventService.create(user.getId(), weekly);

        List<Occurrence> month = eventService.occurrences(user.getId(), DAY, DAY.plusDays(27));

        assertThat(month).extracting(o -> o.start().toLocalDate())
                .containsExactly(DAY, DAY.plusDays(7), DAY.plusDays(14), DAY.plusDays(21));
        assertThat(month).allSatisfy(o -> assertThat(o.recurring()).isTrue());
    }

    @Test
    void allDayEventCoversEachDayItSpans() {
        AppUser user = userService.register("evt3@example.com", "secret-pass", "Evt3");
        EventCommand trip = new EventCommand(personalCalendarId(user), "旅行", null, null, true,
                DAY, null, DAY.plusDays(2), null, RecurrenceFreq.NONE, 1, null);
        eventService.create(user.getId(), trip);

        List<Occurrence> found = eventService.occurrences(user.getId(), DAY.minusDays(1), DAY.plusDays(4));

        assertThat(found).singleElement().satisfies(o -> {
            assertThat(o.coversDate(DAY.minusDays(1))).isFalse();
            assertThat(o.coversDate(DAY)).isTrue();
            assertThat(o.coversDate(DAY.plusDays(2))).isTrue();
            assertThat(o.coversDate(DAY.plusDays(3))).isFalse();
        });
    }

    @Test
    void rejectsInvalidInput() {
        AppUser user = userService.register("evt4@example.com", "secret-pass", "Evt4");
        Long calendarId = personalCalendarId(user);

        assertThatThrownBy(() -> eventService.create(user.getId(), meeting(calendarId, "  ")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> eventService.create(user.getId(), new EventCommand(calendarId, "反了", null, null, false,
                DAY, LocalTime.of(10, 0), DAY, LocalTime.of(9, 0), RecurrenceFreq.NONE, 1, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void strangersCannotSeeOrChangeAnEvent() {
        AppUser owner = userService.register("evt5@example.com", "secret-pass", "Evt5");
        AppUser stranger = userService.register("evt6@example.com", "secret-pass", "Evt6");
        Event event = eventService.create(owner.getId(), meeting(personalCalendarId(owner), "私事"));

        assertThatThrownBy(() -> eventService.find(event.getId(), stranger.getId()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> eventService.delete(event.getId(), stranger.getId()))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(eventService.occurrences(stranger.getId(), DAY, DAY)).isEmpty();
    }

    @Test
    void viewerCanReadButNotEditAndFreeBusyOnlySeesBusy() {
        AppUser owner = userService.register("evt7@example.com", "secret-pass", "Evt7");
        AppUser viewer = userService.register("evt8@example.com", "secret-pass", "Evt8");
        AppUser busyOnly = userService.register("evt9@example.com", "secret-pass", "Evt9");
        Calendar shared = calendars.save(new Calendar("共用", "#ff8800", owner, false));
        members.save(new CalendarMember(shared, owner, CalendarRole.OWNER));
        members.save(new CalendarMember(shared, viewer, CalendarRole.VIEWER));
        members.save(new CalendarMember(shared, busyOnly, CalendarRole.FREE_BUSY));
        Event event = eventService.create(owner.getId(), meeting(shared.getId(), "機密會議"));

        assertThat(eventService.find(event.getId(), viewer.getId()).editable()).isFalse();
        assertThatThrownBy(() -> eventService.update(event.getId(), viewer.getId(), meeting(shared.getId(), "改")))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> eventService.create(viewer.getId(), meeting(shared.getId(), "新")))
                .isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> eventService.find(event.getId(), busyOnly.getId()))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(eventService.occurrences(busyOnly.getId(), DAY, DAY)).singleElement().satisfies(o -> {
            assertThat(o.title()).isEqualTo("忙碌");
            assertThat(o.busyOnly()).isTrue();
            assertThat(o.location()).isNull();
        });
    }

    @Test
    void updateAndDeleteWork() {
        AppUser user = userService.register("evt10@example.com", "secret-pass", "Evt10");
        Event event = eventService.create(user.getId(), meeting(personalCalendarId(user), "舊標題"));

        eventService.update(event.getId(), user.getId(), meeting(personalCalendarId(user), "新標題"));
        assertThat(eventService.occurrences(user.getId(), DAY, DAY))
                .singleElement().satisfies(o -> assertThat(o.title()).isEqualTo("新標題"));

        eventService.delete(event.getId(), user.getId());
        assertThat(eventService.occurrences(user.getId(), DAY, DAY)).isEmpty();
    }
}
