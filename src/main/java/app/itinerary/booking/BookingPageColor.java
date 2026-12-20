package app.itinerary.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 某個帳號替某個預約頁選的顏色(首頁側欄的色塊與日曆上的「預約的活動」)。
 * 只影響他自己的畫面;沒有資料列代表用預設色。顏色一律是 {@code #rrggbb}(會被放進 style)。
 */
@Entity
@Table(name = "booking_page_color")
public class BookingPageColor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "page_id", nullable = false)
    private Long pageId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 7)
    private String color;

    protected BookingPageColor() {
    }

    public BookingPageColor(Long pageId, Long userId, String color) {
        this.pageId = pageId;
        this.userId = userId;
        this.color = color;
    }

    public Long getPageId() { return pageId; }
    public Long getUserId() { return userId; }
    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }
}
