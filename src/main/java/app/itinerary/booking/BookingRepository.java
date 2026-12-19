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

    /** 這個帳號在這個預約頁還沒結束的預約(已取消的預約會被刪除,所以不會算進來)。 */
    @Query("""
            select b from Booking b
            where b.page.id = :pageId and b.bookerUserId = :userId and b.endAt > :now
            order by b.startAt
            """)
    List<Booking> findUpcomingByBooker(Long pageId, Long userId, Instant now);

    @Query("""
            select b from Booking b join fetch b.page p join fetch p.owner join fetch p.calendar
            where b.cancelToken = :token
            """)
    Optional<Booking> findByToken(String token);

    /** 這個帳號當預約者的預約中,與 [from, to) 有重疊的(含預約頁,畫日曆要用標題)。 */
    @Query("""
            select b from Booking b join fetch b.page
            where b.bookerUserId = :userId and b.startAt < :to and b.endAt > :from
            """)
    List<Booking> findByBookerOverlapping(Long userId, Instant from, Instant to);

    /** 這些預約頁收到的預約中,與 [from, to) 有重疊的(含預約頁,畫日曆要用)。 */
    @Query("""
            select b from Booking b join fetch b.page
            where b.page.id in :pageIds and b.startAt < :to and b.endAt > :from
            """)
    List<Booking> findOverlappingForPages(java.util.Collection<Long> pageIds, Instant from, Instant to);

    @Query("select b from Booking b join fetch b.page p join fetch p.owner where b.id = :id")
    Optional<Booking> findWithPage(Long id);
}
