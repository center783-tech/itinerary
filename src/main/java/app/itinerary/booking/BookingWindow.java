package app.itinerary.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.time.LocalTime;

/**
 * 每週固定的一段可預約時間,例如「週一 09:00–12:00」。
 * {@code dayOfWeek} 用 java.time 的慣例:1 = 週一 … 7 = 週日。
 */
@Embeddable
public record BookingWindow(
        @Column(name = "day_of_week", nullable = false) int dayOfWeek,
        @Column(name = "start_time", nullable = false) LocalTime startTime,
        @Column(name = "end_time", nullable = false) LocalTime endTime) {
}
