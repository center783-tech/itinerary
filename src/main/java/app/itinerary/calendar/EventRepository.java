package app.itinerary.calendar;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface EventRepository extends JpaRepository<Event, Long> {

    /** 這個活動是不是預約產生的(有預約指向它)。預約活動只能透過預約頁取消,不能直接修改或刪除。 */
    @Query("select count(b) > 0 from Booking b where b.eventId = :eventId")
    boolean isBookingEvent(Long eventId);

    /** 一批活動 id 裡,哪些是預約產生的。 */
    @Query("select b.eventId from Booking b where b.eventId in :eventIds")
    List<Long> bookingEventIds(java.util.Collection<Long> eventIds);

    /**
     * Events that might show up in [from, to): anything that starts before the window and
     * either repeats or ends after it starts. Repeats are expanded by the caller.
     */
    @Query("""
            select e from Event e join fetch e.calendar
            where e.calendar.id in :calendarIds
              and e.startAt < :to
              and (e.recurrenceFreq <> app.itinerary.calendar.RecurrenceFreq.NONE or e.endAt > :from)
            """)
    List<Event> findCandidates(Collection<Long> calendarIds, Instant from, Instant to);

    /**
     * 日曆搜尋:這些行事曆上,標題、地點或說明含有 {@code pattern} 的活動(呼叫端已轉小寫、用 ! 跳脫 % _ !)。
     * 重複活動只有一筆,由呼叫端挑要顯示哪一場。
     */
    @Query("""
            select e from Event e join fetch e.calendar
            where e.calendar.id in :calendarIds
              and (lower(e.title) like :pattern escape '!'
                   or lower(coalesce(e.location, '')) like :pattern escape '!'
                   or lower(coalesce(e.description, '')) like :pattern escape '!')
            order by e.startAt desc
            """)
    List<Event> search(Collection<Long> calendarIds, String pattern, Pageable pageable);

    /** 這些行事曆上的全部活動(含已經過去的),給 ICS 訂閱用;重複活動只有一筆,由訂閱端自己展開。 */
    @Query("select e from Event e join fetch e.calendar where e.calendar.id in :calendarIds order by e.id")
    List<Event> findAllOn(Collection<Long> calendarIds);
}
