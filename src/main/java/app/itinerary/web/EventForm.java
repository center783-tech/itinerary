package app.itinerary.web;

import app.itinerary.calendar.Event;
import app.itinerary.calendar.EventCommand;
import app.itinerary.calendar.RecurrenceFreq;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.springframework.format.annotation.DateTimeFormat;

public class EventForm {

    private static final LocalTime DEFAULT_START = LocalTime.of(9, 0);
    private static final LocalTime DEFAULT_END = LocalTime.of(10, 0);

    @NotNull(message = "請選擇行事曆")
    private Long calendarId;

    @NotBlank(message = "請輸入標題")
    @Size(max = 200, message = "標題最多 200 字")
    private String title;

    @Size(max = 5000, message = "說明最多 5000 字")
    private String description;

    @Size(max = 200, message = "地點最多 200 字")
    private String location;

    private boolean allDay;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate startDate;

    @DateTimeFormat(iso = DateTimeFormat.ISO.TIME)
    private LocalTime startTime = DEFAULT_START;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate endDate;

    @DateTimeFormat(iso = DateTimeFormat.ISO.TIME)
    private LocalTime endTime = DEFAULT_END;

    private RecurrenceFreq freq = RecurrenceFreq.NONE;

    private int interval = 1;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate until;

    /** On today the suggested start is the next full hour, so the default is never already past. */
    public static EventForm forNewEvent(Long calendarId, LocalDate date, LocalDateTime now) {
        EventForm form = new EventForm();
        form.calendarId = calendarId;
        form.startDate = date;
        form.endDate = date;
        if (date.equals(now.toLocalDate())) {
            // 例如現在 14:20 → 預設 15:00–16:00。
            LocalDateTime nextHour = now.truncatedTo(ChronoUnit.HOURS).plusHours(1);
            // 23 點之後下一個整點已經是明天,這時沿用預設值(使用者得自己改日期);
            // 23:00 開始的活動結束時間只能到 23:59,不能跨到隔天。
            if (nextHour.toLocalDate().equals(date)) {
                form.startTime = nextHour.toLocalTime();
                form.endTime = nextHour.getHour() == 23 ? LocalTime.of(23, 59) : nextHour.plusHours(1).toLocalTime();
            }
        }
        return form;
    }

    public static EventForm from(Event event, ZoneId zone) {
        EventForm form = new EventForm();
        ZonedDateTime start = event.getStartAt().atZone(zone);
        ZonedDateTime end = event.getEndAt().atZone(zone);
        form.calendarId = event.getCalendar().getId();
        form.title = event.getTitle();
        form.description = event.getDescription();
        form.location = event.getLocation();
        form.allDay = event.isAllDay();
        form.startDate = start.toLocalDate();
        form.freq = event.getRecurrenceFreq();
        form.interval = event.getRecurrenceInterval();
        form.until = event.getRecurrenceUntil();
        if (event.isAllDay()) {
            form.endDate = end.toLocalDate().minusDays(1);
        } else {
            form.startTime = start.toLocalTime();
            form.endDate = end.toLocalDate();
            form.endTime = end.toLocalTime();
        }
        return form;
    }

    public EventCommand toCommand() {
        return new EventCommand(calendarId, title, description, location, allDay,
                startDate, startTime, endDate, endTime, freq, interval, until);
    }

    public Long getCalendarId() { return calendarId; }
    public void setCalendarId(Long calendarId) { this.calendarId = calendarId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public boolean isAllDay() { return allDay; }
    public void setAllDay(boolean allDay) { this.allDay = allDay; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalTime getStartTime() { return startTime; }
    public void setStartTime(LocalTime startTime) { this.startTime = startTime; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public LocalTime getEndTime() { return endTime; }
    public void setEndTime(LocalTime endTime) { this.endTime = endTime; }
    public RecurrenceFreq getFreq() { return freq; }
    public void setFreq(RecurrenceFreq freq) { this.freq = freq; }
    public int getInterval() { return interval; }
    public void setInterval(int interval) { this.interval = interval; }
    public LocalDate getUntil() { return until; }
    public void setUntil(LocalDate until) { this.until = until; }
}
