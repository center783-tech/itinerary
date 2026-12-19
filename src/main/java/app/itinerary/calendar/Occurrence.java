package app.itinerary.calendar;

import java.time.LocalDate;
import java.time.ZonedDateTime;

/**
 * One event as it appears on screen. All times are in the app's zone; all-day
 * ones start at midnight and their end is the midnight after the last day.
 * {@code busyOnly} means the viewer may only see that the time is taken.
 */
public record Occurrence(
        Long eventId,
        Long calendarId,
        String calendarName,
        String title,
        String location,
        String color,
        boolean allDay,
        ZonedDateTime start,
        ZonedDateTime end,
        boolean recurring,
        boolean editable,
        boolean busyOnly,
        String link) {

    /** 一般行事曆活動的場次(點下去開活動頁,沒有自訂連結)。 */
    public Occurrence(Long eventId, Long calendarId, String calendarName, String title, String location,
                      String color, boolean allDay, ZonedDateTime start, ZonedDateTime end, boolean recurring,
                      boolean editable, boolean busyOnly) {
        this(eventId, calendarId, calendarName, title, location, color, allDay, start, end, recurring, editable,
                busyOnly, null);
    }

    /**
     * 這個場次有沒有碰到 first..last(含)任何一天。
     * 兩段時間重疊的條件是「各自的開始都早於對方的結束」;全天活動的結束是隔天 00:00(不含),
     * 所以用日期比較時結束日要是「晚於」first,而不是「不早於」。
     */
    public boolean touchesDays(LocalDate first, LocalDate last) {
        if (allDay) {
            return !start.toLocalDate().isAfter(last) && end.toLocalDate().isAfter(first);
        }
        return start.isBefore(last.plusDays(1).atStartOfDay(start.getZone()))
                && end.isAfter(first.atStartOfDay(start.getZone()));
    }

    /** 這個場次有沒有佔到某一天;跨午夜的活動會同時出現在兩天。 */
    public boolean coversDate(LocalDate date) {
        if (allDay) {
            return !date.isBefore(start.toLocalDate()) && date.isBefore(end.toLocalDate());
        }
        ZonedDateTime dayStart = date.atStartOfDay(start.getZone());
        ZonedDateTime dayEnd = date.plusDays(1).atStartOfDay(start.getZone());
        return start.isBefore(dayEnd) && end.isAfter(dayStart);
    }
}
