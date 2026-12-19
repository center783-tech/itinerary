package app.itinerary.calendar;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CalendarInvitationRepository extends JpaRepository<CalendarInvitation, Long> {

    @Query("""
            select i from CalendarInvitation i join fetch i.calendar join fetch i.invitedBy
            where lower(i.email) = lower(:email)
            order by i.id
            """)
    List<CalendarInvitation> findPendingForEmail(String email);

    @Query("select i from CalendarInvitation i where i.calendar.id = :calendarId order by i.id")
    List<CalendarInvitation> findByCalendar(Long calendarId);

    Optional<CalendarInvitation> findByCalendarIdAndEmailIgnoreCase(Long calendarId, String email);
}
