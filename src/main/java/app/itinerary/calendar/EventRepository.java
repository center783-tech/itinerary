package app.itinerary.calendar;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface EventRepository extends JpaRepository<Event, Long> {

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

    /** 這些行事曆上的全部活動(含已經過去的),給 ICS 訂閱用;重複活動只有一筆,由訂閱端自己展開。 */
    @Query("select e from Event e join fetch e.calendar where e.calendar.id in :calendarIds order by e.id")
    List<Event> findAllOn(Collection<Long> calendarIds);
}
