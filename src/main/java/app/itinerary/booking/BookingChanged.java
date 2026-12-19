package app.itinerary.booking;

import java.time.Instant;

/** 預約有變動(有人預約、預約者取消),讓其他功能(例如推播通知主人)可以接著處理。 */
public record BookingChanged(Kind kind, Long pageId, String pageTitle, Long ownerId, String bookerName,
                             Instant start, Instant end, int slotCount) {

    public enum Kind {
        CREATED,
        CANCELLED_BY_BOOKER
    }

    /** 要在預約資料還載入得到頁面資料時呼叫(findBySlugForUpdate / findByToken 都在交易內)。 */
    static BookingChanged of(Kind kind, Booking booking) {
        BookingPage page = booking.getPage();
        return new BookingChanged(kind, page.getId(), page.getTitle(), page.getOwner().getId(),
                booking.getBookerName(), booking.getStartAt(), booking.getEndAt(), booking.getSlotCount());
    }
}