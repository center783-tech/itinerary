package app.itinerary.calendar;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * What a user typed into the event form. Dates and times are wall-clock values in the
 * app's time zone; for an all-day event {@code endDate} is the last day, inclusive.
 */
public record EventCommand(
        Long calendarId,
        String title,
        String description,
        String location,
        boolean allDay,
        LocalDate startDate,
        LocalTime startTime,
        LocalDate endDate,
        LocalTime endTime,
        RecurrenceFreq freq,
        int interval,
        LocalDate until) {
}
