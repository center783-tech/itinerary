package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;

import app.itinerary.calendar.Calendar;
import app.itinerary.calendar.CalendarMember;
import app.itinerary.calendar.CalendarMemberRepository;
import app.itinerary.calendar.CalendarRepository;
import app.itinerary.calendar.CalendarRole;
import app.itinerary.calendar.CalendarService;
import app.itinerary.calendar.Event;
import app.itinerary.calendar.EventCommand;
import app.itinerary.calendar.EventRepository;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.RecurrenceFreq;
import app.itinerary.push.PushService;
import app.itinerary.push.ReminderService;
import app.itinerary.user.AppUser;
import app.itinerary.user.UserService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** 「現在」固定在 2030-06-17(週一)09:00 台北時間。 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
@Import({PushTestConfig.class, ReminderServiceTest.FixedClock.class})
class ReminderServiceTest {

    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final LocalDate TODAY = LocalDate.of(2030, 6, 17);

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2030-06-17T01:00:00Z"), ZoneId.of("UTC"));
        }
    }

    @Autowired UserService users;
    @Autowired CalendarService calendars;
    @Autowired CalendarRepository calendarRows;
    @Autowired CalendarMemberRepository memberRows;
    @Autowired EventService events;
    @Autowired EventRepository eventRows;
    @Autowired PushService push;
    @Autowired ReminderService reminders;
    @Autowired RecordingPushSender sender;

    private AppUser user;
    private Long calendarId;

    @BeforeEach
    void setUp() {
        sender.reset();
        user = users.register("remind" + System.nanoTime() + "@example.com", "secret-pass", "提醒");
        calendarId = calendars.calendarList(user.getId()).getFirst().getCalendar().getId();
        push.subscribe(user.getId(), "https://fcm.googleapis.com/fcm/send/r" + System.nanoTime(),
                PushServiceTest.validPublicKey(), PushServiceTest.validAuth());
    }

    private Event timed(String title, LocalDate day, String from, String to, RecurrenceFreq freq) {
        return events.create(user.getId(), new EventCommand(calendarId, title, null, "台北", false,
                day, LocalTime.parse(from), day, LocalTime.parse(to), freq, 1, null));
    }

    @Test
    void remindsEventsStartingWithinTheLeadTimeExactlyOnce() {
        timed("九點八分的會", TODAY, "09:08", "10:00", RecurrenceFreq.NONE);   // 8 分鐘後:在 10 分鐘內
        timed("九點半的會", TODAY, "09:30", "10:00", RecurrenceFreq.NONE);     // 30 分鐘後:還沒到
        timed("明天的會", TODAY.plusDays(1), "09:05", "10:00", RecurrenceFreq.NONE);

        assertThat(reminders.tick()).isEqualTo(1);

        assertThat(sender.sent()).singleElement().satisfies(s -> {
            assertThat(s.payload()).contains("\"title\":\"九點八分的會\"").contains("09:08 開始").contains("約 8 分鐘後")
                    .contains("台北").contains("\"url\":\"/events/");
        });
        // 每分鐘都會再跑一輪,同一場不能重複提醒。
        assertThat(reminders.tick()).isZero();
        assertThat(sender.sent()).hasSize(1);
    }

    @Test
    void aRepeatingEventIsRemindedForTodaysOccurrenceOnly() {
        // 兩週前就開始的每週活動:新增時不允許過去的時間,所以直接寫入資料庫,模擬一個早就存在的活動。
        Event weekly = new Event(calendarRows.findById(calendarId).orElseThrow(), user);
        weekly.setTitle("每週一早會");
        weekly.setTimeZone("Asia/Taipei");
        weekly.setStartAt(TODAY.minusDays(14).atTime(9, 5).atZone(TAIPEI).toInstant());
        weekly.setEndAt(TODAY.minusDays(14).atTime(9, 30).atZone(TAIPEI).toInstant());
        weekly.setRecurrenceFreq(RecurrenceFreq.WEEKLY);
        eventRows.save(weekly);

        assertThat(reminders.tick()).isEqualTo(1);
        assertThat(sender.sent().getFirst().payload()).contains("每週一早會").contains("09:05 開始");
    }

    @Test
    void skipsAllDayStartedAndAlreadyPastEvents() {
        events.create(user.getId(), new EventCommand(calendarId, "全天", null, null, true,
                TODAY, null, TODAY, null, RecurrenceFreq.NONE, 1, null));
        // 08:50 開始、已經進行中:建立時間點已過,只能直接寫入資料庫。
        Event started = new Event(calendarRows.findById(calendarId).orElseThrow(), user);
        started.setTitle("已經開始");
        started.setTimeZone("Asia/Taipei");
        started.setStartAt(TODAY.atTime(8, 50).atZone(TAIPEI).toInstant());
        started.setEndAt(TODAY.atTime(9, 50).atZone(TAIPEI).toInstant());
        eventRows.save(started);

        assertThat(reminders.tick()).isZero();
        assertThat(sender.sent()).isEmpty();
    }

    @Test
    void respectsTheUsersLeadTimeAndTheOffSwitch() {
        timed("九點二十分", TODAY, "09:20", "10:00", RecurrenceFreq.NONE);

        users.updateReminderMinutes(user.getId(), 10);
        assertThat(reminders.tick()).isZero(); // 20 分鐘後,超過 10 分鐘

        users.updateReminderMinutes(user.getId(), 30);
        assertThat(reminders.tick()).isEqualTo(1); // 改成 30 分鐘前就進入範圍

        sender.reset();
        timed("九點十分", TODAY, "09:10", "10:00", RecurrenceFreq.NONE);
        users.updateReminderMinutes(user.getId(), 0);
        assertThat(reminders.tick()).isZero(); // 關閉提醒
        assertThat(sender.sent()).isEmpty();
    }

    @Test
    void peopleWithoutADeviceAreNotBotheredAndBusyOnlyEventsAreNotRevealed() {
        AppUser owner = users.register("remindowner" + System.nanoTime() + "@example.com", "secret-pass", "擁有者");
        Calendar shared = calendarRows.save(new Calendar("機密", "#ff8800", owner, false));
        memberRows.save(new CalendarMember(shared, owner, CalendarRole.OWNER));
        memberRows.save(new CalendarMember(shared, user, CalendarRole.FREE_BUSY));
        events.create(owner.getId(), new EventCommand(shared.getId(), "機密會議", null, null, false,
                TODAY, LocalTime.of(9, 5), TODAY, LocalTime.of(10, 0), RecurrenceFreq.NONE, 1, null));

        // owner 沒有任何推播裝置;user 有裝置但只看得到「忙碌」,不該收到提醒。
        assertThat(reminders.tick()).isZero();
        assertThat(sender.sent()).isEmpty();
    }

    @Test
    void sharedCalendarEventsRemindEveryMemberWhoCanSeeThem() {
        AppUser owner = users.register("remindowner2" + System.nanoTime() + "@example.com", "secret-pass", "擁有者");
        push.subscribe(owner.getId(), "https://fcm.googleapis.com/fcm/send/o" + System.nanoTime(),
                PushServiceTest.validPublicKey(), PushServiceTest.validAuth());
        Calendar shared = calendarRows.save(new Calendar("共用", "#ff8800", owner, false));
        memberRows.save(new CalendarMember(shared, owner, CalendarRole.OWNER));
        memberRows.save(new CalendarMember(shared, user, CalendarRole.VIEWER));
        events.create(owner.getId(), new EventCommand(shared.getId(), "大家的會", null, null, false,
                TODAY, LocalTime.of(9, 5), TODAY, LocalTime.of(10, 0), RecurrenceFreq.NONE, 1, null));

        assertThat(reminders.tick()).isEqualTo(2);
        assertThat(sender.sent()).hasSize(2).allSatisfy(s -> assertThat(s.payload()).contains("大家的會"));
    }

    @Test
    void reminderChoicesAreValidated() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> users.updateReminderMinutes(user.getId(), 7))
                .isInstanceOf(IllegalArgumentException.class);
        users.updateReminderMinutes(user.getId(), 1440);
        assertThat(users.reminderMinutes(user.getId())).isEqualTo(1440);
    }
}