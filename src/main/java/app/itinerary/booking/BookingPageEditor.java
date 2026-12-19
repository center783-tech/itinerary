package app.itinerary.booking;

import app.itinerary.user.AppUser;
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
 * 預約頁的共用編輯者。建立者({@link BookingPage#getOwner()})可以加入或移除;
 * 共用編輯者能修改設定、取消預約、刪除預約頁,但不能管理共用編輯者,也不能更換預約寫入的行事曆。
 */
@Entity
@Table(name = "booking_page_editor")
public class BookingPageEditor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "page_id")
    private BookingPage page;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private AppUser user;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected BookingPageEditor() {
    }

    public BookingPageEditor(BookingPage page, AppUser user) {
        this.page = page;
        this.user = user;
    }

    public Long getId() { return id; }
    public BookingPage getPage() { return page; }
    public AppUser getUser() { return user; }
    public Instant getCreatedAt() { return createdAt; }
}
