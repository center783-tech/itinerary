package app.itinerary.calendar;

import app.itinerary.user.AppUser;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CalendarService {

    static final String DEFAULT_COLOR = "#4f7cff";

    private final CalendarRepository calendars;
    private final CalendarMemberRepository members;

    public CalendarService(CalendarRepository calendars, CalendarMemberRepository members) {
        this.calendars = calendars;
        this.members = members;
    }

    @Transactional
    public Calendar createPersonalCalendar(AppUser user) {
        Calendar calendar = calendars.save(new Calendar(user.getDisplayName(), DEFAULT_COLOR, user, true));
        members.save(new CalendarMember(calendar, user, CalendarRole.OWNER));
        return calendar;
    }

    /** The calendars a user can see, personal first; like Google's CalendarList. */
    @Transactional(readOnly = true)
    public List<CalendarMember> calendarList(Long userId) {
        return members.findCalendarListForUser(userId);
    }
}
