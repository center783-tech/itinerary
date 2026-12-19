package app.itinerary.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 某個帳號在首頁側欄取消勾選了某個預約頁:這個預約頁的預約活動不再顯示在他的日曆上。
 * 只影響畫面,不影響預約本身、空檔計算與行事曆裡的資料。沒有資料列代表顯示。
 */
@Entity
@Table(name = "booking_page_hidden")
public class BookingPageHidden {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "page_id", nullable = false)
    private Long pageId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    protected BookingPageHidden() {
    }

    public BookingPageHidden(Long pageId, Long userId) {
        this.pageId = pageId;
        this.userId = userId;
    }

    public Long getId() { return id; }
    public Long getPageId() { return pageId; }
    public Long getUserId() { return userId; }
}
