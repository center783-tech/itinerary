package app.itinerary.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * 一筆預約。{@code (page_id, start_at)} 在資料庫有唯一鍵:兩個人同時搶同一個時段時,
 * 只有一個寫得進去,另一個會失敗,這是防止重複預約的最後一道防線。
 */
@Entity
@Table(name = "booking")
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "page_id")
    private BookingPage page;

    /** 預約成功時建在主人行事曆上的活動。主人把活動刪掉時,資料庫會連這筆預約一起刪掉。 */
    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Column(name = "booker_name", nullable = false)
    private String bookerName;

    @Column(name = "booker_email", nullable = false)
    private String bookerEmail;

    private String note;

    /** 這筆預約占了幾個預約點(預約者一次可以連續預約好幾個)。 */
    @Column(name = "slot_count", nullable = false)
    private int slotCount = 1;

    /** 預約者的帳號;登入後才能預約,舊的匿名預約是 null。 */
    @Column(name = "booker_user_id")
    private Long bookerUserId;

    /** 預約者用來取消的連結代號;只有預約者拿得到。 */
    @Column(name = "cancel_token", nullable = false, unique = true)
    private String cancelToken;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Booking() {
    }

    public Booking(BookingPage page, Long eventId, Instant startAt, Instant endAt,
                   String bookerName, String bookerEmail, String note, String cancelToken) {
        this(page, eventId, startAt, endAt, bookerName, bookerEmail, note, cancelToken, 1);
    }

    public Booking(BookingPage page, Long eventId, Instant startAt, Instant endAt,
                   String bookerName, String bookerEmail, String note, String cancelToken, int slotCount) {
        this.slotCount = slotCount;
        this.page = page;
        this.eventId = eventId;
        this.startAt = startAt;
        this.endAt = endAt;
        this.bookerName = bookerName;
        this.bookerEmail = bookerEmail;
        this.note = note;
        this.cancelToken = cancelToken;
    }

    public Long getId() { return id; }
    public BookingPage getPage() { return page; }
    public Long getEventId() { return eventId; }
    public Instant getStartAt() { return startAt; }
    public Instant getEndAt() { return endAt; }
    public String getBookerName() { return bookerName; }
    public String getBookerEmail() { return bookerEmail; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public int getSlotCount() { return slotCount; }
    public Long getBookerUserId() { return bookerUserId; }
    public void setBookerUserId(Long bookerUserId) { this.bookerUserId = bookerUserId; }
    public String getCancelToken() { return cancelToken; }
    public Instant getCreatedAt() { return createdAt; }
}
