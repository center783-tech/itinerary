package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;

import app.itinerary.calendar.Event;
import app.itinerary.calendar.EventExpander;
import app.itinerary.calendar.RecurrenceFreq;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventExpanderTest {

    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static Event timed(ZoneId zone, LocalDateTime start, LocalDateTime end) {
        Event event = new Event(null, null);
        event.setTimeZone(zone.getId());
        event.setStartAt(start.atZone(zone).toInstant());
        event.setEndAt(end.atZone(zone).toInstant());
        return event;
    }

    private static Instant at(ZoneId zone, int year, int month, int day) {
        return LocalDate.of(year, month, day).atStartOfDay(zone).toInstant();
    }

    @Test
    void singleEventAppearsOnlyInsideItsWindow() {
        Event event = timed(TAIPEI, LocalDateTime.of(2027, 3, 10, 9, 0), LocalDateTime.of(2027, 3, 10, 10, 0));

        assertThat(EventExpander.expand(event, at(TAIPEI, 2027, 3, 10), at(TAIPEI, 2027, 3, 11))).hasSize(1);
        assertThat(EventExpander.expand(event, at(TAIPEI, 2027, 3, 11), at(TAIPEI, 2027, 3, 12))).isEmpty();
        assertThat(EventExpander.expand(event, at(TAIPEI, 2027, 3, 9), at(TAIPEI, 2027, 3, 10))).isEmpty();
    }

    @Test
    void weeklyEventRepeatsOnTheSameWeekdayUntilTheEndDate() {
        Event event = timed(TAIPEI, LocalDateTime.of(2027, 1, 4, 9, 0), LocalDateTime.of(2027, 1, 4, 10, 0));
        event.setRecurrenceFreq(RecurrenceFreq.WEEKLY);
        event.setRecurrenceUntil(LocalDate.of(2027, 1, 25));

        List<EventExpander.Span> spans = EventExpander.expand(event, at(TAIPEI, 2027, 1, 1), at(TAIPEI, 2027, 3, 1));

        assertThat(spans).extracting(s -> s.start().toLocalDate())
                .containsExactly(LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 11),
                        LocalDate.of(2027, 1, 18), LocalDate.of(2027, 1, 25));
    }

    @Test
    void intervalSkipsPeriodsAndWindowFarFromStartStillWorks() {
        Event event = timed(TAIPEI, LocalDateTime.of(2020, 1, 1, 9, 0), LocalDateTime.of(2020, 1, 1, 10, 0));
        event.setRecurrenceFreq(RecurrenceFreq.DAILY);
        event.setRecurrenceInterval(3);

        List<EventExpander.Span> spans = EventExpander.expand(event, at(TAIPEI, 2027, 3, 1), at(TAIPEI, 2027, 3, 8));

        // 2020-01-01 plus a multiple of 3 days: 2027-03-01 is 2616 days later, which is a multiple of 3.
        assertThat(spans).extracting(s -> s.start().toLocalDate())
                .containsExactly(LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 4), LocalDate.of(2027, 3, 7));
    }

    @Test
    void weeklyMeetingKeepsItsWallClockTimeAcrossDaylightSaving() {
        // US clocks go forward on 2027-03-14; a 09:00 meeting stays at 09:00 New York time.
        Event event = timed(NEW_YORK, LocalDateTime.of(2027, 3, 8, 9, 0), LocalDateTime.of(2027, 3, 8, 10, 0));
        event.setRecurrenceFreq(RecurrenceFreq.WEEKLY);

        List<EventExpander.Span> spans = EventExpander.expand(event, at(NEW_YORK, 2027, 3, 8), at(NEW_YORK, 2027, 3, 20));

        assertThat(spans).hasSize(2);
        assertThat(spans.get(0).start().toInstant()).isEqualTo(Instant.parse("2027-03-08T14:00:00Z"));
        assertThat(spans.get(1).start().toInstant()).isEqualTo(Instant.parse("2027-03-15T13:00:00Z"));
        assertThat(spans.get(1).start().toLocalTime()).isEqualTo(java.time.LocalTime.of(9, 0));
    }

    @Test
    void monthlyOnThe31stClampsToShortMonthsAndComesBack() {
        Event event = timed(TAIPEI, LocalDateTime.of(2027, 1, 31, 9, 0), LocalDateTime.of(2027, 1, 31, 10, 0));
        event.setRecurrenceFreq(RecurrenceFreq.MONTHLY);

        List<EventExpander.Span> spans = EventExpander.expand(event, at(TAIPEI, 2027, 1, 1), at(TAIPEI, 2027, 5, 1));

        assertThat(spans).extracting(s -> s.start().toLocalDate())
                .containsExactly(LocalDate.of(2027, 1, 31), LocalDate.of(2027, 2, 28),
                        LocalDate.of(2027, 3, 31), LocalDate.of(2027, 4, 30));
    }

    @Test
    void multiDayAllDayEventKeepsItsLengthWhenRepeating() {
        Event event = new Event(null, null);
        event.setTimeZone(TAIPEI.getId());
        event.setAllDay(true);
        event.setStartAt(at(TAIPEI, 2027, 5, 3));
        event.setEndAt(at(TAIPEI, 2027, 5, 6)); // May 3, 4 and 5
        event.setRecurrenceFreq(RecurrenceFreq.WEEKLY);

        List<EventExpander.Span> spans = EventExpander.expand(event, at(TAIPEI, 2027, 5, 9), at(TAIPEI, 2027, 5, 20));

        assertThat(spans).hasSize(2);
        ZonedDateTime second = spans.get(1).start();
        assertThat(second.toLocalDate()).isEqualTo(LocalDate.of(2027, 5, 17));
        assertThat(spans.get(1).end().toLocalDate()).isEqualTo(LocalDate.of(2027, 5, 20));
    }
}
