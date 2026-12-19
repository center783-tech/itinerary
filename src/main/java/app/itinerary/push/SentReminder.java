package app.itinerary.push;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** 某個使用者的某一場活動已經提醒過了。重複活動每一場的 occurrenceStart 不同,各自算一次。 */
@Entity
@Table(name = "sent_reminder")
public class SentReminder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "occurrence_start", nullable = false)
    private Instant occurrenceStart;

    @Column(name = "sent_at", nullable = false)
    private Instant sentAt;

    protected SentReminder() {
    }

    public SentReminder(Long userId, Long eventId, Instant occurrenceStart, Instant sentAt) {
        this.userId = userId;
        this.eventId = eventId;
        this.occurrenceStart = occurrenceStart;
        this.sentAt = sentAt;
    }

    public Long getUserId() { return userId; }
    public Long getEventId() { return eventId; }
    public Instant getOccurrenceStart() { return occurrenceStart; }
}