package app.itinerary.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.time.LocalDate;
import java.time.LocalTime;

/** 指定日期模式的一個預約點:某一天的「開始–結束」。 */
@Embeddable
public record BookingDateWindow(
        @Column(name = "on_date", nullable = false) LocalDate date,
        @Column(name = "start_time", nullable = false) LocalTime startTime,
        @Column(name = "end_time", nullable = false) LocalTime endTime) {
}
