package app.itinerary.calendar;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CalendarMemberRepository extends JpaRepository<CalendarMember, Long> {

    @Query("""
            select m from CalendarMember m join fetch m.calendar c
            where m.user.id = :userId
            order by c.personal desc, c.name
            """)
    List<CalendarMember> findCalendarListForUser(Long userId);

    Optional<CalendarMember> findByCalendarIdAndUserId(Long calendarId, Long userId);

    @Query("select m from CalendarMember m join fetch m.user where m.calendar.id = :calendarId order by m.id")
    List<CalendarMember> findByCalendarWithUser(Long calendarId);

    Optional<CalendarMember> findByIdAndCalendarId(Long id, Long calendarId);
}
