package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.calendar.Calendar;
import app.itinerary.calendar.CalendarInvitation;
import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.CalendarRole;
import app.itinerary.calendar.CalendarService;
import app.itinerary.calendar.EventCommand;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.RecurrenceFreq;
import app.itinerary.user.AppUser;
import app.itinerary.user.UserService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SharingServiceTest {

    private static final LocalDate DAY = LocalDate.now(ZoneId.of("Asia/Taipei")).plusDays(20);

    @Autowired UserService users;
    @Autowired CalendarService calendars;
    @Autowired EventService events;

    private AppUser user(String name) {
        return users.register(name + "@share.example.com", "secret-pass", name);
    }

    private void addEvent(AppUser who, Long calendarId, String title) {
        events.create(who.getId(), new EventCommand(calendarId, title, null, null, false,
                DAY, LocalTime.of(9, 0), DAY, LocalTime.of(10, 0), RecurrenceFreq.NONE, 1, null));
    }

    @Test
    void invitedPersonAcceptsAndThenSeesTheCalendarsEvents() {
        AppUser owner = user("owner1");
        AppUser guest = user("guest1");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "家人", "#ff8800");
        addEvent(owner, shared.getId(), "全家聚餐");

        // 邀請送出前,對方看不到這個行事曆也看不到活動。
        assertThat(events.occurrences(guest.getId(), DAY, DAY)).isEmpty();

        calendars.invite(shared.getId(), owner.getId(), "  Guest1@Share.Example.com ", CalendarRole.VIEWER);
        List<CalendarInvitation> pending = calendars.pendingInvitations(guest.getId());
        assertThat(pending).singleElement().satisfies(i -> {
            assertThat(i.getCalendar().getName()).isEqualTo("家人");
            assertThat(i.getRole()).isEqualTo(CalendarRole.VIEWER);
        });

        calendars.acceptInvitation(pending.getFirst().getId(), guest.getId());

        assertThat(calendars.pendingInvitations(guest.getId())).isEmpty();
        assertThat(events.occurrences(guest.getId(), DAY, DAY)).singleElement().satisfies(o -> {
            assertThat(o.title()).isEqualTo("全家聚餐");
            assertThat(o.color()).isEqualTo("#ff8800");
            assertThat(o.editable()).isFalse();
        });
    }

    @Test
    void inviteWaitsForSomeoneWhoRegistersLater() {
        AppUser owner = user("owner2");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "社團", "#00aa88");
        calendars.invite(shared.getId(), owner.getId(), "later@share.example.com", CalendarRole.EDITOR);

        AppUser later = users.register("later@share.example.com", "secret-pass", "Later");

        assertThat(calendars.pendingInvitations(later.getId())).hasSize(1);
    }

    @Test
    void declineRemovesTheInvitationWithoutJoining() {
        AppUser owner = user("owner3");
        AppUser guest = user("guest3");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "專案", "#123456");
        calendars.invite(shared.getId(), owner.getId(), guest.getEmail(), CalendarRole.EDITOR);
        Long invitationId = calendars.pendingInvitations(guest.getId()).getFirst().getId();

        calendars.declineInvitation(invitationId, guest.getId());

        assertThat(calendars.pendingInvitations(guest.getId())).isEmpty();
        assertThat(calendars.calendarList(guest.getId())).hasSize(1); // 只有自己的個人行事曆
    }

    @Test
    void invitationsCannotBeUsedByAnotherAccount() {
        AppUser owner = user("owner4");
        AppUser guest = user("guest4");
        AppUser nosy = user("nosy4");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "私密", "#123456");
        calendars.invite(shared.getId(), owner.getId(), guest.getEmail(), CalendarRole.EDITOR);
        Long invitationId = calendars.pendingInvitations(guest.getId()).getFirst().getId();

        assertThatThrownBy(() -> calendars.acceptInvitation(invitationId, nosy.getId()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> calendars.declineInvitation(invitationId, nosy.getId()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void inviteRejectsBadInput() {
        AppUser owner = user("owner5");
        AppUser member = user("member5");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "測試", "#123456");
        calendars.invite(shared.getId(), owner.getId(), member.getEmail(), CalendarRole.VIEWER);
        calendars.acceptInvitation(calendars.pendingInvitations(member.getId()).getFirst().getId(), member.getId());

        assertThatThrownBy(() -> calendars.invite(shared.getId(), owner.getId(), "not-an-email", CalendarRole.VIEWER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calendars.invite(shared.getId(), owner.getId(), "x@y.example.com", CalendarRole.OWNER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calendars.invite(shared.getId(), owner.getId(), member.getEmail(), CalendarRole.EDITOR))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("已經是成員");
    }

    @Test
    void invitingTheSamePersonTwiceOnlyUpdatesTheRole() {
        AppUser owner = user("owner6");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "重複", "#123456");

        calendars.invite(shared.getId(), owner.getId(), "twice@share.example.com", CalendarRole.VIEWER);
        calendars.invite(shared.getId(), owner.getId(), "TWICE@share.example.com", CalendarRole.EDITOR);

        assertThat(calendars.details(shared.getId(), owner.getId()).invitations())
                .singleElement().satisfies(i -> assertThat(i.getRole()).isEqualTo(CalendarRole.EDITOR));
    }

    @Test
    void onlyTheOwnerManagesTheCalendar() {
        AppUser owner = user("owner7");
        AppUser editor = user("editor7");
        AppUser stranger = user("stranger7");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "權限", "#123456");
        calendars.invite(shared.getId(), owner.getId(), editor.getEmail(), CalendarRole.EDITOR);
        calendars.acceptInvitation(calendars.pendingInvitations(editor.getId()).getFirst().getId(), editor.getId());

        assertThatThrownBy(() -> calendars.invite(shared.getId(), editor.getId(), "a@b.example.com", CalendarRole.VIEWER))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> calendars.updateCalendar(shared.getId(), editor.getId(), "改名", "#000000"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> calendars.deleteCalendar(shared.getId(), editor.getId()))
                .isInstanceOf(AccessDeniedException.class);
        // 不是成員的人連行事曆存在都不該知道。
        assertThatThrownBy(() -> calendars.details(shared.getId(), stranger.getId()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void ownerChangesRolesAndMembersCanLeave() {
        AppUser owner = user("owner8");
        AppUser member = user("member8");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "角色", "#123456");
        calendars.invite(shared.getId(), owner.getId(), member.getEmail(), CalendarRole.VIEWER);
        calendars.acceptInvitation(calendars.pendingInvitations(member.getId()).getFirst().getId(), member.getId());
        CalendarMember memberRow = calendars.details(shared.getId(), owner.getId()).members().stream()
                .filter(m -> m.getRole() == CalendarRole.VIEWER).findFirst().orElseThrow();
        CalendarMember ownerRow = calendars.details(shared.getId(), owner.getId()).me();

        calendars.changeRole(shared.getId(), memberRow.getId(), owner.getId(), CalendarRole.EDITOR);
        assertThat(events.editableCalendars(member.getId())).extracting(m -> m.getCalendar().getId())
                .contains(shared.getId());

        assertThatThrownBy(() -> calendars.changeRole(shared.getId(), ownerRow.getId(), owner.getId(), CalendarRole.EDITOR))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calendars.removeMember(shared.getId(), ownerRow.getId(), owner.getId()))
                .isInstanceOf(IllegalArgumentException.class);

        // 成員自己退出。
        calendars.removeMember(shared.getId(), memberRow.getId(), member.getId());
        assertThat(calendars.calendarList(member.getId())).hasSize(1);
    }

    @Test
    void aMemberCannotRemoveSomeoneElse() {
        AppUser owner = user("owner9");
        AppUser a = user("a9");
        AppUser b = user("b9");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "互踢", "#123456");
        for (AppUser u : List.of(a, b)) {
            calendars.invite(shared.getId(), owner.getId(), u.getEmail(), CalendarRole.EDITOR);
            calendars.acceptInvitation(calendars.pendingInvitations(u.getId()).getFirst().getId(), u.getId());
        }
        CalendarMember bRow = calendars.details(shared.getId(), owner.getId()).members().stream()
                .filter(m -> m.getUser().getId().equals(b.getId())).findFirst().orElseThrow();

        assertThatThrownBy(() -> calendars.removeMember(shared.getId(), bRow.getId(), a.getId()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void hidingACalendarRemovesItsEventsFromTheOverlay() {
        AppUser owner = user("owner10");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "疊加", "#123456");
        addEvent(owner, shared.getId(), "共用活動");
        assertThat(events.occurrences(owner.getId(), DAY, DAY)).hasSize(1);

        calendars.setVisible(shared.getId(), owner.getId(), false);
        assertThat(events.occurrences(owner.getId(), DAY, DAY)).isEmpty();

        calendars.setVisible(shared.getId(), owner.getId(), true);
        assertThat(events.occurrences(owner.getId(), DAY, DAY)).hasSize(1);
    }

    @Test
    void colorOverrideOnlyChangesMyOwnView() {
        AppUser owner = user("owner11");
        AppUser member = user("member11");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "顏色", "#111111");
        addEvent(owner, shared.getId(), "有色活動");
        calendars.invite(shared.getId(), owner.getId(), member.getEmail(), CalendarRole.VIEWER);
        calendars.acceptInvitation(calendars.pendingInvitations(member.getId()).getFirst().getId(), member.getId());

        calendars.setPreferences(shared.getId(), member.getId(), true, "#ABCDEF");

        assertThat(events.occurrences(member.getId(), DAY, DAY)).singleElement()
                .satisfies(o -> assertThat(o.color()).isEqualTo("#abcdef")); // 存檔時統一轉小寫
        assertThat(events.occurrences(owner.getId(), DAY, DAY)).singleElement()
                .satisfies(o -> assertThat(o.color()).isEqualTo("#111111"));

        calendars.setPreferences(shared.getId(), member.getId(), true, "");
        assertThat(events.occurrences(member.getId(), DAY, DAY)).singleElement()
                .satisfies(o -> assertThat(o.color()).isEqualTo("#111111"));
    }

    @Test
    void colorsMustBeHexToKeepCssOutOfTheStyleAttribute() {
        AppUser owner = user("owner12");

        for (String bad : new String[] {"red", "#12345", "#12345g", "#111111;background:url(x)", ""}) {
            assertThatThrownBy(() -> calendars.createSharedCalendar(owner.getId(), "壞顏色", bad))
                    .as(bad).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void deletingASharedCalendarRemovesItsEventsButPersonalOnesCannotBeDeleted() {
        AppUser owner = user("owner13");
        Calendar shared = calendars.createSharedCalendar(owner.getId(), "要刪的", "#123456");
        addEvent(owner, shared.getId(), "會消失的活動");
        Long personalId = calendars.calendarList(owner.getId()).getFirst().getCalendar().getId();

        assertThatThrownBy(() -> calendars.deleteCalendar(personalId, owner.getId()))
                .isInstanceOf(IllegalArgumentException.class);

        calendars.deleteCalendar(shared.getId(), owner.getId());

        assertThat(calendars.calendarList(owner.getId())).hasSize(1);
        assertThat(events.occurrences(owner.getId(), DAY, DAY)).isEmpty();
    }
}
