package app.itinerary.calendar;

import app.itinerary.user.AppUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * One event, or the first occurrence of a repeating one. Times are stored as instants;
 * {@code timeZone} is the zone the event was written in and the one repeats follow, so a
 * weekly 09:00 meeting stays at 09:00 across daylight-saving changes. An all-day event
 * runs from local midnight of its first day to local midnight after its last day.
 */
@Entity
@Table(name = "calendar_event")
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "calendar_id")
    private Calendar calendar;

    @Column(nullable = false)
    private String title;

    private String description;

    private String location;

    @Column(name = "all_day", nullable = false)
    private boolean allDay;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Column(name = "time_zone", nullable = false)
    private String timeZone;

    @Enumerated(EnumType.STRING)
    @Column(name = "recurrence_freq", nullable = false, length = 10)
    private RecurrenceFreq recurrenceFreq = RecurrenceFreq.NONE;

    @Column(name = "recurrence_interval", nullable = false)
    private int recurrenceInterval = 1;

    /** Last day a repeat may start on, inclusive, in the event's zone. Null repeats forever. */
    @Column(name = "recurrence_until")
    private LocalDate recurrenceUntil;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by")
    private AppUser createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Event() {
    }

    public Event(Calendar calendar, AppUser createdBy) {
        this.calendar = calendar;
        this.createdBy = createdBy;
    }

    public Long getId() { return id; }
    public Calendar getCalendar() { return calendar; }
    public void setCalendar(Calendar calendar) { this.calendar = calendar; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public boolean isAllDay() { return allDay; }
    public void setAllDay(boolean allDay) { this.allDay = allDay; }
    public Instant getStartAt() { return startAt; }
    public void setStartAt(Instant startAt) { this.startAt = startAt; }
    public Instant getEndAt() { return endAt; }
    public void setEndAt(Instant endAt) { this.endAt = endAt; }
    public String getTimeZone() { return timeZone; }
    public void setTimeZone(String timeZone) { this.timeZone = timeZone; }
    public RecurrenceFreq getRecurrenceFreq() { return recurrenceFreq; }
    public void setRecurrenceFreq(RecurrenceFreq recurrenceFreq) { this.recurrenceFreq = recurrenceFreq; }
    public int getRecurrenceInterval() { return recurrenceInterval; }
    public void setRecurrenceInterval(int recurrenceInterval) { this.recurrenceInterval = recurrenceInterval; }
    public LocalDate getRecurrenceUntil() { return recurrenceUntil; }
    public void setRecurrenceUntil(LocalDate recurrenceUntil) { this.recurrenceUntil = recurrenceUntil; }
    public AppUser getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }

    public ZoneId zone() { return ZoneId.of(timeZone); }

    public boolean isRecurring() { return recurrenceFreq != RecurrenceFreq.NONE; }
}
