package app.itinerary.calendar;

import app.itinerary.user.AppUser;
import app.itinerary.user.AppUserRepository;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CalendarService {

    static final String DEFAULT_COLOR = "#4f7cff";

    /** 顏色會被放進 style 屬性,所以只接受 #rrggbb,避免有人塞進其他 CSS。 */
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private final CalendarRepository calendars;
    private final CalendarMemberRepository members;
    private final CalendarInvitationRepository invitations;
    private final AppUserRepository users;

    public CalendarService(CalendarRepository calendars, CalendarMemberRepository members,
                           CalendarInvitationRepository invitations, AppUserRepository users) {
        this.calendars = calendars;
        this.members = members;
        this.invitations = invitations;
        this.users = users;
    }

    /** 一個行事曆的設定頁需要的全部資料。 */
    public record Details(Calendar calendar, CalendarMember me,
                          List<CalendarMember> members, List<CalendarInvitation> invitations) {
        public boolean isOwner() {
            return me.getRole() == CalendarRole.OWNER;
        }
    }

    @Transactional
    public Calendar createPersonalCalendar(AppUser user) {
        Calendar calendar = calendars.save(new Calendar(user.getDisplayName(), DEFAULT_COLOR, user, true));
        members.save(new CalendarMember(calendar, user, CalendarRole.OWNER));
        return calendar;
    }

    /** 沒有個人行事曆就建一個(管理者用 SQL 新增的帳號第一次登入時)。 */
    @Transactional
    public void ensurePersonalCalendar(AppUser user) {
        if (!calendars.existsByOwnerIdAndPersonalTrue(user.getId())) {
            createPersonalCalendar(user);
        }
    }

    /** The calendars a user can see, personal first; like Google's CalendarList. */
    @Transactional(readOnly = true)
    public List<CalendarMember> calendarList(Long userId) {
        return members.findCalendarListForUser(userId);
    }

    @Transactional
    public Calendar createSharedCalendar(Long userId, String name, String color) {
        AppUser user = users.findById(userId).orElseThrow(CalendarService::notFound);
        Calendar calendar = calendars.save(new Calendar(cleanName(name), cleanColor(color), user, false));
        members.save(new CalendarMember(calendar, user, CalendarRole.OWNER));
        return calendar;
    }

    @Transactional(readOnly = true)
    public Details details(Long calendarId, Long userId) {
        CalendarMember me = membership(calendarId, userId);
        me.getCalendar().getName(); // 在 session 還開著時載入延遲載入的行事曆
        // 只看忙碌時段的成員不該知道還有誰;受邀名單只有擁有者看得到。
        boolean seesMembers = me.getRole() != CalendarRole.FREE_BUSY;
        return new Details(
                me.getCalendar(),
                me,
                seesMembers ? members.findByCalendarWithUser(calendarId) : List.of(),
                me.getRole() == CalendarRole.OWNER ? invitations.findByCalendar(calendarId) : List.of());
    }

    @Transactional
    public void updateCalendar(Long calendarId, Long userId, String name, String color) {
        Calendar calendar = requireOwner(calendarId, userId).getCalendar();
        calendar.setName(cleanName(name));
        calendar.setColor(cleanColor(color));
    }

    /** 個人行事曆不能刪;刪除共用行事曆時,成員、活動、邀請、預約頁由資料庫的 ON DELETE CASCADE 一併清掉。 */
    @Transactional
    public void deleteCalendar(Long calendarId, Long userId) {
        Calendar calendar = requireOwner(calendarId, userId).getCalendar();
        if (calendar.isPersonal()) {
            throw new IllegalArgumentException("個人行事曆不能刪除");
        }
        calendars.deleteByCalendarId(calendar.getId());
    }

    @Transactional
    public CalendarInvitation invite(Long calendarId, Long userId, String email, CalendarRole role) {
        CalendarMember owner = requireOwner(calendarId, userId);
        if (role == null || role == CalendarRole.OWNER) {
            throw new IllegalArgumentException("邀請時不能指定為擁有者");
        }
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Email 格式不正確");
        }
        // 已經是成員的人不必再邀請;對方可能尚未註冊,所以先用 Email 找帳號,找得到才檢查成員身分。
        boolean alreadyMember = users.findByEmailIgnoreCase(normalized)
                .flatMap(u -> members.findByCalendarIdAndUserId(calendarId, u.getId()))
                .isPresent();
        if (alreadyMember) {
            throw new IllegalArgumentException("這個人已經是成員");
        }
        // 同一個 Email 重複邀請只會更新權限,不會產生兩筆。
        CalendarInvitation invitation = invitations.findByCalendarIdAndEmailIgnoreCase(calendarId, normalized)
                .orElseGet(() -> new CalendarInvitation(owner.getCalendar(), normalized, role, owner.getUser()));
        invitation.setRole(role);
        return invitations.save(invitation);
    }

    @Transactional
    public void cancelInvitation(Long calendarId, Long invitationId, Long userId) {
        requireOwner(calendarId, userId);
        CalendarInvitation invitation = invitations.findById(invitationId)
                .filter(i -> i.getCalendar().getId().equals(calendarId))
                .orElseThrow(CalendarService::notFound);
        invitations.delete(invitation);
    }

    /** 寄給這個使用者 Email 的邀請。邀請不寄信,對方登入後在畫面上看到。 */
    @Transactional(readOnly = true)
    public List<CalendarInvitation> pendingInvitations(Long userId) {
        AppUser user = users.findById(userId).orElseThrow(CalendarService::notFound);
        return invitations.findPendingForEmail(user.getEmail());
    }

    @Transactional
    public void acceptInvitation(Long invitationId, Long userId) {
        AppUser user = users.findById(userId).orElseThrow(CalendarService::notFound);
        CalendarInvitation invitation = invitationFor(invitationId, user);
        // 先確認還不是成員再加入,避免重複點擊或兩個分頁同時接受造成唯一鍵衝突。
        if (members.findByCalendarIdAndUserId(invitation.getCalendar().getId(), userId).isEmpty()) {
            members.save(new CalendarMember(invitation.getCalendar(), user, invitation.getRole()));
        }
        invitations.delete(invitation);
    }

    @Transactional
    public void declineInvitation(Long invitationId, Long userId) {
        AppUser user = users.findById(userId).orElseThrow(CalendarService::notFound);
        invitations.delete(invitationFor(invitationId, user));
    }

    @Transactional
    public void changeRole(Long calendarId, Long memberId, Long userId, CalendarRole role) {
        requireOwner(calendarId, userId);
        if (role == null || role == CalendarRole.OWNER) {
            throw new IllegalArgumentException("每個行事曆只有一位擁有者");
        }
        CalendarMember target = members.findByIdAndCalendarId(memberId, calendarId)
                .orElseThrow(CalendarService::notFound);
        if (target.getRole() == CalendarRole.OWNER) {
            throw new IllegalArgumentException("不能變更擁有者的權限");
        }
        target.setRole(role);
    }

    /** 擁有者可以移除任何非擁有者;其他成員只能移除自己(退出)。擁有者本人不能退出。 */
    @Transactional
    public void removeMember(Long calendarId, Long memberId, Long userId) {
        CalendarMember me = membership(calendarId, userId);
        CalendarMember target = members.findByIdAndCalendarId(memberId, calendarId)
                .orElseThrow(CalendarService::notFound);
        boolean leaving = target.getId().equals(me.getId());
        if (!leaving && me.getRole() != CalendarRole.OWNER) {
            throw new AccessDeniedException("只有擁有者可以移除其他成員");
        }
        if (target.getRole() == CalendarRole.OWNER) {
            throw new IllegalArgumentException("擁有者不能退出,請改為刪除行事曆");
        }
        members.delete(target);
    }

    /** 成員自己的顯示偏好:要不要疊加顯示,以及自己看到的顏色(留空就用行事曆原本的顏色)。 */
    @Transactional
    public void setPreferences(Long calendarId, Long userId, boolean visible, String colorOverride) {
        CalendarMember me = membership(calendarId, userId);
        me.setVisible(visible);
        me.setColorOverride(colorOverride == null || colorOverride.isBlank() ? null : cleanColor(colorOverride));
    }

    @Transactional
    public void setVisible(Long calendarId, Long userId, boolean visible) {
        membership(calendarId, userId).setVisible(visible);
    }

    /** 不是成員的人一律當作行事曆不存在(404),不洩漏它是否存在。 */
    private CalendarMember membership(Long calendarId, Long userId) {
        return members.findByCalendarIdAndUserId(calendarId, userId).orElseThrow(CalendarService::notFound);
    }

    private CalendarMember requireOwner(Long calendarId, Long userId) {
        CalendarMember member = membership(calendarId, userId);
        if (!member.getRole().canManageMembers()) {
            throw new AccessDeniedException("只有擁有者可以這麼做");
        }
        return member;
    }

    /** 邀請只能由 Email 相符的人處理;別人的邀請一律當作不存在。 */
    private CalendarInvitation invitationFor(Long invitationId, AppUser user) {
        return invitations.findById(invitationId)
                .filter(i -> i.getEmail().equalsIgnoreCase(user.getEmail()))
                .orElseThrow(CalendarService::notFound);
    }

    private static String cleanName(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty() || trimmed.length() > 100) {
            throw new IllegalArgumentException("名稱需為 1 到 100 個字");
        }
        return trimmed;
    }

    private static String cleanColor(String color) {
        if (color == null || !COLOR.matcher(color.trim()).matches()) {
            throw new IllegalArgumentException("顏色格式不正確");
        }
        return color.trim().toLowerCase(Locale.ROOT);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
