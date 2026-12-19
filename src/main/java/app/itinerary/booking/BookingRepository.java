package app.itinerary.booking;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    /** 與 [from, to) 有重疊的預約:開始早於 to,而且結束晚於 from。 */
    @Query("select b from Booking b where b.page.id = :pageId and b.startAt < :to and b.endAt > :from")
    List<Booking> findOverlapping(Long pageId, Instant from, Instant to);

    @Query("select b from Booking b where b.page.id = :pageId and b.endAt > :now order by b.startAt")
    List<Booking> findUpcoming(Long pageId, Instant now);

    @Query("""
            select b from Booking b join fetch b.page p join fetch p.owner join fetch p.calendar
            where b.cancelToken = :token
            """)
    Optional<Booking> findByToken(String token);

    @Query("select b from Booking b join fetch b.page p join fetch p.owner where b.id = :id")
    Optional<Booking> findWithPage(Long id);
}
