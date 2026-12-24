package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.booking.Booking;
import app.itinerary.booking.BookingDateWindow;
import app.itinerary.booking.BookingPage;
import app.itinerary.booking.BookingRepository;
import app.itinerary.booking.BookingService;
import app.itinerary.booking.BookingService.PageCommand;
import app.itinerary.booking.BookingWindow;
import app.itinerary.booking.ScheduleMode;
import app.itinerary.calendar.CalendarService;
import app.itinerary.calendar.EventCommand;
import app.itinerary.calendar.EventService;
import app.itinerary.calendar.RecurrenceFreq;
import app.itinerary.user.AppUser;
import app.itinerary.user.UserRole;
import app.itinerary.user.UserService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 「現在」固定在 2030-06-17(週一)09:00 台北時間。 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
@Import(BookingServiceTest.FixedClock.class)
class BookingServiceTest {

    private static final LocalDate MONDAY = LocalDate.of(2030, 6, 17);
    private static final LocalDate TUESDAY = MONDAY.plusDays(1);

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
    @Autowired EventService events;
    @Autowired BookingService bookings;
    @Autowired BookingRepository bookingRows;

    private AppUser owner;
    private Long calendarId;

    /** 週一到週五各三個預約點 09–10、10–11、11–12,至少提前 2 小時,開放 14 天。 */
    private BookingPage newPage(String email) {
        owner = users.register(email, "secret-pass", "主人", UserRole.CREATOR);
        calendarId = calendars.calendarList(owner.getId()).getFirst().getCalendar().getId();
        List<BookingWindow> weekdays = IntStream.rangeClosed(1, 5).boxed()
                .flatMap(d -> IntStream.of(9, 10, 11)
                        .mapToObj(h -> new BookingWindow(d, LocalTime.of(h, 0), LocalTime.of(h + 1, 0))))
                .toList();
        return bookings.createPage(owner.getId(),
                new PageCommand(calendarId, "諮詢", "說明", 2, 14, true, weekdays));
    }

    private List<LocalTime> startTimes(BookingPage page, LocalDate day) {
        return bookings.slots(page, day, day).stream().map(s -> s.start().toLocalTime()).toList();
    }

    private void addOwnerEvent(LocalDate day, LocalTime from, LocalTime to) {
        events.create(owner.getId(), new EventCommand(calendarId, "別的事", null, null, false,
                day, from, day, to, RecurrenceFreq.NONE, 1, null));
    }

    @Test
    void slotsFollowTheWeeklyWindowAndTheNoticePeriod() {
        BookingPage page = newPage("b1@example.com");

        // 現在是週一 09:00,要提前 2 小時,所以今天只剩 11:00 這一格。
        assertThat(startTimes(page, MONDAY)).containsExactly(LocalTime.of(11, 0));
        assertThat(startTimes(page, TUESDAY)).containsExactly(LocalTime.of(9, 0), LocalTime.of(10, 0), LocalTime.of(11, 0));
        // 週六、週日沒有設定時段。
        assertThat(startTimes(page, MONDAY.plusDays(5))).isEmpty();
        assertThat(startTimes(page, MONDAY.plusDays(6))).isEmpty();
    }

    @Test
    void slotsThatAlreadyStartedAreNeitherOfferedNorBookableEvenWithoutNotice() {
        owner = users.register("past0@example.com", "secret-pass", "主人", UserRole.CREATOR);
        calendarId = calendars.calendarList(owner.getId()).getFirst().getCalendar().getId();
        // 週一 08–09、09–10、10–11,不需提前通知;現在是週一 09:00(台北)。
        List<BookingWindow> monday = IntStream.of(8, 9, 10)
                .mapToObj(h -> new BookingWindow(1, LocalTime.of(h, 0), LocalTime.of(h + 1, 0))).toList();
        BookingPage page = bookings.createPage(owner.getId(),
                new PageCommand(calendarId, "諮詢", null, 0, 14, true, monday));

        // 08:00 已過、09:00 正好開始,都不再開放;10:00 和下週一照常。
        assertThat(startTimes(page, MONDAY)).containsExactly(LocalTime.of(10, 0));
        assertThat(startTimes(page, MONDAY.plusDays(7)))
                .containsExactly(LocalTime.of(8, 0), LocalTime.of(9, 0), LocalTime.of(10, 0));

        // 後端也擋:直接送出已開始的時段會被拒絕,登入帳號預約也一樣。
        for (LocalDateTime started : List.of(MONDAY.atTime(8, 0), MONDAY.atTime(9, 0))) {
            assertThatThrownBy(() -> bookings.book(page.getSlug(), started, "訪客", "g@example.com", null))
                    .as(started.toString()).isInstanceOf(BookingService.SlotUnavailableException.class);
            assertThatThrownBy(() -> bookings.bookForUser(page.getSlug(), started, owner.getId(), null))
                    .as(started.toString()).isInstanceOf(BookingService.SlotUnavailableException.class);
        }
        assertThat(bookings.book(page.getSlug(), MONDAY.atTime(10, 0), "訪客", "g@example.com", null)).isNotNull();
    }

    @Test
    void slotsOutsideTheOpenRangeAreNotOffered() {
        BookingPage page = newPage("b2@example.com");

        // 開放 14 天:第 14 天(7/1,週一)還可以,第 15 天(7/2)不行。
        assertThat(startTimes(page, MONDAY.plusDays(14))).isNotEmpty();
        assertThat(startTimes(page, MONDAY.plusDays(15))).isEmpty();
        assertThat(startTimes(page, MONDAY.minusDays(3))).isEmpty();
    }

    @Test
    void existingEventsOnTheOwnersCalendarBlockOverlappingSlots() {
        BookingPage page = newPage("b3@example.com");
        // 10:00–11:30 的活動會擋掉 10:00 和 11:00 兩格,只剩 09:00。
        addOwnerEvent(TUESDAY, LocalTime.of(10, 0), LocalTime.of(11, 30));

        assertThat(startTimes(page, TUESDAY)).containsExactly(LocalTime.of(9, 0));
    }

    @Test
    void allDayEventsDoNotBlockBooking() {
        BookingPage page = newPage("b4@example.com");
        events.create(owner.getId(), new EventCommand(calendarId, "紀念日", null, null, true,
                TUESDAY, null, TUESDAY, null, RecurrenceFreq.NONE, 1, null));

        assertThat(startTimes(page, TUESDAY)).hasSize(3);
    }

    @Test
    void theBookingPrefixIsOnlyRemovedFromTheStart() {
        assertThat(EventService.withoutBookingPrefix("預約:小華")).isEqualTo("小華");
        assertThat(EventService.withoutBookingPrefix("預約： 小華")).isEqualTo("小華");
        assertThat(EventService.withoutBookingPrefix("週會預約:小華")).isEqualTo("週會預約:小華");
        assertThat(EventService.withoutBookingPrefix("預約")).isEqualTo("預約");
        assertThat(EventService.withoutBookingPrefix("預約:")).isEqualTo("預約:");
    }

    @Test
    void bookingCreatesAnEventAndTakesTheSlot() {
        BookingPage page = newPage("b5@example.com");

        Booking booking = bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), " 小華 ", "Hua@Example.com", "想聊聊");

        assertThat(booking.getBookerName()).isEqualTo("小華");
        assertThat(booking.getBookerEmail()).isEqualTo("hua@example.com");
        assertThat(booking.getCancelToken()).hasSizeGreaterThanOrEqualTo(30);
        assertThat(events.occurrences(owner.getId(), TUESDAY, TUESDAY)).singleElement().satisfies(o -> {
            assertThat(o.title()).isEqualTo("預約:小華");
            assertThat(o.start().toLocalTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(o.end().toLocalTime()).isEqualTo(LocalTime.of(10, 0));
        });
        // 日曆畫面用的場次只留名字;提醒與通知用的 occurrences(上面)仍是存在資料庫裡的原標題。
        assertThat(events.calendarOccurrences(owner.getId(), TUESDAY, TUESDAY)).singleElement()
                .satisfies(o -> assertThat(o.title()).isEqualTo("小華"));
        assertThat(startTimes(page, TUESDAY)).containsExactly(LocalTime.of(10, 0), LocalTime.of(11, 0));
        assertThatThrownBy(() -> bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), "別人", "b@example.com", null))
                .isInstanceOf(BookingService.SlotUnavailableException.class);
    }

    @Test
    void timesThatAreNotOfferedSlotsAreRejected() {
        BookingPage page = newPage("b6@example.com");

        for (LocalDateTime bad : List.of(
                TUESDAY.atTime(9, 30),            // 不在格子上
                TUESDAY.atTime(12, 0),            // 超出時段
                TUESDAY.atTime(8, 0),             // 時段之前
                MONDAY.atTime(9, 0),              // 提前通知期內
                MONDAY.minusDays(1).atTime(9, 0), // 已過去
                MONDAY.plusDays(5).atTime(9, 0),  // 週六
                MONDAY.plusDays(30).atTime(9, 0)  // 超出開放天數
        )) {
            assertThatThrownBy(() -> bookings.book(page.getSlug(), bad, "壞人", "x@example.com", null))
                    .as(bad.toString()).isInstanceOf(BookingService.SlotUnavailableException.class);
        }
        assertThat(events.occurrences(owner.getId(), MONDAY, MONDAY.plusDays(14))).isEmpty();
    }

    @Test
    void bookerDetailsAreValidated() {
        BookingPage page = newPage("b7@example.com");
        LocalDateTime when = TUESDAY.atTime(9, 0);

        assertThatThrownBy(() -> bookings.book(page.getSlug(), when, " ", "a@example.com", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> bookings.book(page.getSlug(), when, "名", "not-an-email", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> bookings.book(page.getSlug(), when, "名", "a@example.com", "x".repeat(1001)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(startTimes(page, TUESDAY)).hasSize(3);
    }

    @Test
    void cancellingFreesTheSlotAndRemovesTheEvent() {
        BookingPage page = newPage("b8@example.com");
        Booking booking = bookings.book(page.getSlug(), TUESDAY.atTime(10, 0), "小明", "m@example.com", null);

        bookings.cancel(booking.getCancelToken());

        assertThat(events.occurrences(owner.getId(), TUESDAY, TUESDAY)).isEmpty();
        assertThat(startTimes(page, TUESDAY)).hasSize(3);
        assertThatThrownBy(() -> bookings.findByToken(booking.getCancelToken()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void ownerCanCancelABookingAndSeeUpcomingOnes() {
        BookingPage page = newPage("b9@example.com");
        Booking booking = bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), "小美", "mei@example.com", null);

        assertThat(bookings.upcomingBookings(page.getId(), owner.getId())).hasSize(1);

        bookings.cancelByOwner(booking.getId(), owner.getId());

        assertThat(bookings.upcomingBookings(page.getId(), owner.getId())).isEmpty();
        assertThat(events.occurrences(owner.getId(), TUESDAY, TUESDAY)).isEmpty();
    }

    @Test
    void theDatabaseRefusesTwoBookingsOfTheSameSlot() {
        BookingPage page = newPage("b10@example.com");
        Booking first = bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), "先到", "a@example.com", null);

        // 模擬兩個人同時搶:略過服務層的檢查,直接寫第二筆同一時段的資料。
        Booking duplicate = new Booking(page, first.getEventId(), first.getStartAt(), first.getEndAt(),
                "後到", "b@example.com", null, "another-token-for-the-duplicate-row");

        assertThatThrownBy(() -> bookingRows.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void disabledPagesLookLikeTheyDoNotExist() {
        BookingPage page = newPage("b11@example.com");
        List<BookingWindow> windows = page.getWindows().stream().toList();

        bookings.updatePage(page.getId(), owner.getId(),
                new PageCommand(calendarId, "諮詢", null, 2, 14, false, windows));

        assertThatThrownBy(() -> bookings.findPublic(page.getSlug())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), "名", "a@example.com", null))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void onlyTheOwnerCanSeeOrChangeAPage() {
        BookingPage page = newPage("b12@example.com");
        AppUser other = users.register("b12-other@example.com", "secret-pass", "別人");

        assertThatThrownBy(() -> bookings.getOwned(page.getId(), other.getId())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> bookings.deletePage(page.getId(), other.getId())).isInstanceOf(ResponseStatusException.class);
        assertThat(bookings.pagesOf(other.getId())).isEmpty();
    }

    @Test
    void coEditorsCanManageButOnlyTheCreatorManagesEditorsAndCalendar() {
        BookingPage page = newPage("b20@example.com");
        AppUser editor = users.register("b20-editor@example.com", "secret-pass", "編輯者");
        AppUser regular = users.register("b20-user@example.com", "secret-pass", "一般");
        Long editorCalendar = calendars.calendarList(editor.getId()).getFirst().getCalendar().getId();
        List<BookingWindow> windows = List.of(new BookingWindow(2, LocalTime.of(9, 0), LocalTime.of(10, 0)));

        // 一般使用者:看不到、不能改、不能加編輯者。
        assertThatThrownBy(() -> bookings.getManageable(page.getId(), regular.getId()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> bookings.updatePage(page.getId(), regular.getId(),
                new PageCommand(calendarId, "改", null, 2, 14, true, windows)))
                .isInstanceOf(ResponseStatusException.class);

        // 建立者用 Email 加入(不分大小寫);重複加入、加自己、不存在的帳號都擋下。
        bookings.addEditor(page.getId(), owner.getId(), " B20-Editor@Example.com ");
        assertThatThrownBy(() -> bookings.addEditor(page.getId(), owner.getId(), "b20-editor@example.com"))
                .hasMessageContaining("已經是");
        assertThatThrownBy(() -> bookings.addEditor(page.getId(), owner.getId(), "b20@example.com"))
                .hasMessageContaining("建立者");
        assertThatThrownBy(() -> bookings.addEditor(page.getId(), owner.getId(), "nobody@example.com"))
                .hasMessageContaining("找不到");
        assertThat(bookings.editorsOf(page.getId(), owner.getId())).extracting(AppUser::getEmail)
                .containsExactly("b20-editor@example.com");

        // 共用編輯者:看得到、能改設定與取消預約,但不能加編輯者、不能換行事曆。
        assertThat(bookings.pagesOf(editor.getId())).extracting(BookingPage::getId).containsExactly(page.getId());
        assertThat(bookings.pagesOf(regular.getId())).isEmpty();
        bookings.updatePage(page.getId(), editor.getId(), new PageCommand(calendarId, "編輯者改的", null, 2, 14, true, windows));
        assertThat(bookings.getManageable(page.getId(), owner.getId()).getTitle()).isEqualTo("編輯者改的");
        assertThatThrownBy(() -> bookings.updatePage(page.getId(), editor.getId(),
                new PageCommand(editorCalendar, "換行事曆", null, 2, 14, true, windows)))
                .hasMessageContaining("只有建立者");
        assertThatThrownBy(() -> bookings.addEditor(page.getId(), editor.getId(), "b20-user@example.com"))
                .isInstanceOf(ResponseStatusException.class);

        Booking booking = bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), "小美", "mei@example.com", null);
        assertThat(bookings.upcomingBookings(page.getId(), editor.getId())).hasSize(1);
        assertThatThrownBy(() -> bookings.cancelByOwner(booking.getId(), regular.getId()))
                .isInstanceOf(ResponseStatusException.class);
        bookings.cancelByOwner(booking.getId(), editor.getId());
        assertThat(bookings.upcomingBookings(page.getId(), owner.getId())).isEmpty();

        // 建立者移除後,就跟一般使用者一樣。
        bookings.removeEditor(page.getId(), owner.getId(), editor.getId());
        assertThatThrownBy(() -> bookings.getManageable(page.getId(), editor.getId()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void allUsersEditIncludesAccountsAddedLaterAndOnlyTheCreatorTogglesIt() {
        BookingPage page = newPage("b22@example.com");
        AppUser member = users.register("b22-member@example.com", "secret-pass", "一般");
        assertThatThrownBy(() -> bookings.getManageable(page.getId(), member.getId()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> bookings.setAllUsersEdit(page.getId(), member.getId(), true))
                .isInstanceOf(ResponseStatusException.class);

        bookings.setAllUsersEdit(page.getId(), owner.getId(), true);
        AppUser later = users.register("b22-later@example.com", "secret-pass", "之後才加入");
        assertThat(bookings.getManageable(page.getId(), member.getId()).getId()).isEqualTo(page.getId());
        assertThat(bookings.pagesOf(later.getId())).extracting(BookingPage::getId).containsExactly(page.getId());
        assertThat(bookings.pagesOf(owner.getId())).hasSize(1); // 建立者自己的頁面不會重複列出
        // 開放所有人後,共用編輯者仍然不能加人或切換這個選項。
        assertThatThrownBy(() -> bookings.setAllUsersEdit(page.getId(), member.getId(), false))
                .isInstanceOf(ResponseStatusException.class);

        bookings.setAllUsersEdit(page.getId(), owner.getId(), false);
        assertThat(bookings.pagesOf(later.getId())).isEmpty();
    }

    @Test
    void onlyCreatorsCanCreateBookingPages() {
        AppUser member = users.register("b23-member@example.com", "secret-pass", "一般");
        AppUser admin = users.register("b23-admin@example.com", "secret-pass", "管理員", UserRole.ADMIN);
        AppUser creator = users.register("b23-creator@example.com", "secret-pass", "建立者", UserRole.CREATOR);
        List<BookingWindow> windows = List.of(new BookingWindow(2, LocalTime.of(9, 0), LocalTime.of(10, 0)));
        Long memberCalendar = calendars.calendarList(member.getId()).getFirst().getCalendar().getId();
        Long creatorCalendar = calendars.calendarList(creator.getId()).getFirst().getCalendar().getId();
        // 管理員沒有行事曆,也不能建立預約頁
        assertThat(calendars.calendarList(admin.getId())).isEmpty();
        assertThatThrownBy(() -> bookings.createPage(admin.getId(),
                new PageCommand(memberCalendar, "不行", null, 2, 14, true, windows)))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        assertThatThrownBy(() -> bookings.createPage(member.getId(),
                new PageCommand(memberCalendar, "不行", null, 2, 14, true, windows)))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(bookings.createPage(creator.getId(),
                new PageCommand(creatorCalendar, "可以", null, 2, 14, true, windows)).getId()).isNotNull();
    }

    @Test
    void coEditorCanDeleteThePageAndCanLeave() {
        BookingPage page = newPage("b21@example.com");
        AppUser editor = users.register("b21-editor@example.com", "secret-pass", "編輯者");
        bookings.addEditor(page.getId(), owner.getId(), "b21-editor@example.com");

        bookings.leaveEditors(page.getId(), editor.getId());
        assertThat(bookings.pagesOf(editor.getId())).isEmpty();

        bookings.addEditor(page.getId(), owner.getId(), "b21-editor@example.com");
        bookings.deletePage(page.getId(), editor.getId());
        assertThat(bookings.pagesOf(owner.getId())).isEmpty();
    }

    @Test
    void pageSettingsAreValidated() {
        BookingPage page = newPage("b13@example.com");
        List<BookingWindow> ok = List.of(new BookingWindow(1, LocalTime.of(9, 0), LocalTime.of(12, 0)));

        List<PageCommand> bad = List.of(
                new PageCommand(calendarId, " ", null, 2, 14, true, ok),
                new PageCommand(calendarId, "t", null, -1, 14, true, ok),
                new PageCommand(calendarId, "t", null, 2, 0, true, ok),
                new PageCommand(calendarId, "t", null, 2, 14, true, List.of()),
                // 結束早於開始
                new PageCommand(calendarId, "t", null, 2, 14, true,
                        List.of(new BookingWindow(1, LocalTime.of(12, 0), LocalTime.of(9, 0)))),

                // 結束等於開始
                new PageCommand(calendarId, "t", null, 2, 14, true,
                        List.of(new BookingWindow(1, LocalTime.of(9, 0), LocalTime.of(9, 0)))),
                // 同一天的預約點重疊(9–12 與 11–13)
                new PageCommand(calendarId, "t", null, 2, 14, true, List.of(ok.getFirst(),
                        new BookingWindow(1, LocalTime.of(11, 0), LocalTime.of(13, 0)))));
        for (PageCommand command : bad) {
            assertThatThrownBy(() -> bookings.updatePage(page.getId(), owner.getId(), command))
                    .as(command.toString()).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void deletingAPageRemovesUpcomingBookingEvents() {
        BookingPage page = newPage("b14@example.com");
        bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), "小華", "h@example.com", null);
        assertThat(events.occurrences(owner.getId(), TUESDAY, TUESDAY)).hasSize(1);

        bookings.deletePage(page.getId(), owner.getId());

        assertThat(events.occurrences(owner.getId(), TUESDAY, TUESDAY)).isEmpty();
        assertThat(bookings.pagesOf(owner.getId())).isEmpty();
    }

    @Test
    void aReadOnlyCalendarCannotBeUsedAsTheTarget() {
        BookingPage page = newPage("b15@example.com");
        AppUser other = users.register("b15-other@example.com", "secret-pass", "他人");
        Long othersCalendar = calendars.calendarList(other.getId()).getFirst().getCalendar().getId();

        assertThatThrownBy(() -> bookings.updatePage(page.getId(), owner.getId(),
                new PageCommand(othersCalendar, "t", null, 2, 14, true, page.getWindows())))
                .isInstanceOf(ResponseStatusException.class);
    }

    private List<LocalTime> rangeStarts(BookingPage page, LocalDate day, int count) {
        return bookings.slots(page, day, day, count).stream().map(s -> s.start().toLocalTime()).toList();
    }

    @Test
    void severalConsecutiveSlotsCanBeOffered() {
        BookingPage page = newPage("m1@example.com");

        // 週二 09:00–12:00 共三格:要 2 格有兩種開頭,要 3 格只有 09:00,要 4 格放不下。
        assertThat(rangeStarts(page, TUESDAY, 1)).containsExactly(LocalTime.of(9, 0), LocalTime.of(10, 0), LocalTime.of(11, 0));
        assertThat(rangeStarts(page, TUESDAY, 2)).containsExactly(LocalTime.of(9, 0), LocalTime.of(10, 0));
        assertThat(rangeStarts(page, TUESDAY, 3)).containsExactly(LocalTime.of(9, 0));
        assertThat(rangeStarts(page, TUESDAY, 4)).isEmpty();
        // 傳回的整段從第一格開頭到最後一格結尾。
        assertThat(bookings.slots(page, TUESDAY, TUESDAY, 2).getFirst().end().toLocalTime()).isEqualTo(LocalTime.of(11, 0));
    }

    @Test
    void bookingSeveralSlotsMakesOneLongEventAndTakesEverySlot() {
        BookingPage page = newPage("m2@example.com");

        Booking booking = bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), 2, "長時間", "long@example.com", null);

        assertThat(booking.getEndAt()).isEqualTo(booking.getStartAt().plusSeconds(2 * 3600));
        assertThat(events.occurrences(owner.getId(), TUESDAY, TUESDAY)).singleElement().satisfies(o -> {
            assertThat(o.start().toLocalTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(o.end().toLocalTime()).isEqualTo(LocalTime.of(11, 0));
        });
        // 9–11 被占走,只剩 11:00 這一格。
        assertThat(startTimes(page, TUESDAY)).containsExactly(LocalTime.of(11, 0));
        assertThat(rangeStarts(page, TUESDAY, 2)).isEmpty();
    }

    @Test
    void overlappingRangesWithDifferentStartsAreRejected() {
        BookingPage page = newPage("m3@example.com");
        bookings.book(page.getSlug(), TUESDAY.atTime(10, 0), 2, "先到", "a@example.com", null); // 10–12

        // 開始時間和先到的人不同,但時間重疊:不能預約。
        assertThatThrownBy(() -> bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), 2, "後到", "b@example.com", null))
                .isInstanceOf(BookingService.SlotUnavailableException.class);
        assertThatThrownBy(() -> bookings.book(page.getSlug(), TUESDAY.atTime(11, 0), 1, "後到", "b@example.com", null))
                .isInstanceOf(BookingService.SlotUnavailableException.class);
        // 前面那格沒被占,可以預約單格。
        assertThat(bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), 1, "後到", "b@example.com", null)).isNotNull();
    }

    @Test
    void ownerEventInTheMiddleBlocksTheWholeRange() {
        BookingPage page = newPage("m4@example.com");
        addOwnerEvent(TUESDAY, LocalTime.of(10, 30), LocalTime.of(11, 0));

        // 10:30–11:00 的活動擋住 10:00 那格,所以 9 點起連續兩格(9–11)不成立。
        assertThat(rangeStarts(page, TUESDAY, 2)).isEmpty();
        assertThat(startTimes(page, TUESDAY)).containsExactly(LocalTime.of(9, 0), LocalTime.of(11, 0));
        assertThatThrownBy(() -> bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), 2, "名", "a@example.com", null))
                .isInstanceOf(BookingService.SlotUnavailableException.class);
    }

    @Test
    void eachAccountCanOnlyHoldAsManyBookingsAsThePageAllows() {
        BookingPage page = newPage("m5@example.com");
        AppUser guest = users.register("m5-guest@example.com", "secret-pass", "客人");
        AppUser other = users.register("m5-other@example.com", "secret-pass", "另一位");

        // 預設每個帳號 1 筆;姓名與 Email 取自帳號。
        Booking first = bookings.bookForUser(page.getSlug(), TUESDAY.atTime(9, 0), guest.getId(), null);
        assertThat(first.getBookerName()).isEqualTo("客人");
        assertThat(first.getBookerEmail()).isEqualTo("m5-guest@example.com");
        assertThat(first.getBookerUserId()).isEqualTo(guest.getId());
        assertThatThrownBy(() -> bookings.bookForUser(page.getSlug(), TUESDAY.atTime(10, 0), guest.getId(), null))
                .isInstanceOf(BookingService.BookingLimitReachedException.class);
        // 別的帳號不受影響。
        assertThat(bookings.bookForUser(page.getSlug(), TUESDAY.atTime(10, 0), other.getId(), null)).isNotNull();

        // 取消後名額回來,可以再約。
        bookings.cancel(first.getCancelToken());
        assertThat(bookings.bookForUser(page.getSlug(), TUESDAY.atTime(11, 0), guest.getId(), null)).isNotNull();
        assertThat(bookings.myUpcoming(page, guest.getId())).hasSize(1);
    }

    @Test
    void raisingTheLimitAllowsMoreBookingsPerAccount() {
        BookingPage page = newPage("m5b@example.com");
        bookings.updatePage(page.getId(), owner.getId(), new PageCommand(calendarId, "諮詢", null, 2, 14, true,
                page.getWindows().stream().toList(), 2));
        AppUser guest = users.register("m5b-guest@example.com", "secret-pass", "客人");

        bookings.bookForUser(page.getSlug(), TUESDAY.atTime(9, 0), guest.getId(), null);
        bookings.bookForUser(page.getSlug(), TUESDAY.atTime(10, 0), guest.getId(), null);
        assertThatThrownBy(() -> bookings.bookForUser(page.getSlug(), TUESDAY.atTime(11, 0), guest.getId(), null))
                .isInstanceOf(BookingService.BookingLimitReachedException.class)
                .hasMessageContaining("2 筆預約");
    }

    @Test
    void perUserLimitSettingIsValidated() {
        BookingPage page = newPage("m6@example.com");
        List<BookingWindow> windows = page.getWindows().stream().toList();

        for (int bad : new int[] {0, 11, -1}) {
            assertThatThrownBy(() -> bookings.updatePage(page.getId(), owner.getId(),
                    new PageCommand(calendarId, "諮詢", null, 2, 14, true, windows, bad)))
                    .as("perUserLimit=" + bad).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void cancellingAMultiSlotBookingFreesEverySlot() {
        BookingPage page = newPage("m7@example.com");
        Booking booking = bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), 3, "整個早上", "all@example.com", null);
        assertThat(startTimes(page, TUESDAY)).isEmpty();

        bookings.cancel(booking.getCancelToken());

        assertThat(startTimes(page, TUESDAY)).hasSize(3);
        assertThat(rangeStarts(page, TUESDAY, 3)).containsExactly(LocalTime.of(9, 0));
    }

    // ------------------------------------------------ 自由設定的預約點與日期模式

    private static BookingWindow window(int day, String from, String to) {
        return new BookingWindow(day, LocalTime.parse(from), LocalTime.parse(to));
    }

    private BookingPage pageWith(String email, List<BookingWindow> windows) {
        owner = users.register(email, "secret-pass", "主人", UserRole.CREATOR);
        calendarId = calendars.calendarList(owner.getId()).getFirst().getCalendar().getId();
        return bookings.createPage(owner.getId(), new PageCommand(calendarId, "自由", null, 2, 14, true, windows));
    }

    @Test
    void everyStartAndEndPairIsExactlyOneBookingPoint() {
        BookingPage page = pageWith("f1@example.com", List.of(
                window(2, "09:00", "09:30"), window(2, "10:00", "11:45"), window(2, "14:00", "15:00")));

        // 預約點長度各不相同,而且不會被再切小。
        assertThat(bookings.slots(page, TUESDAY, TUESDAY)).extracting(s -> s.start().toLocalTime() + "-" + s.end().toLocalTime())
                .containsExactly("09:00-09:30", "10:00-11:45", "14:00-15:00");

        Booking booking = bookings.book(page.getSlug(), TUESDAY.atTime(10, 0), "名", "a@example.com", null);
        assertThat(booking.getEndAt()).isEqualTo(booking.getStartAt().plusSeconds(105 * 60));
        assertThat(events.occurrences(owner.getId(), TUESDAY, TUESDAY)).singleElement()
                .satisfies(o -> assertThat(o.end().toLocalTime()).isEqualTo(LocalTime.of(11, 45)));
    }

    @Test
    void onlyBackToBackPointsCountAsConsecutive() {
        BookingPage page = pageWith("f2@example.com", List.of(
                window(2, "09:00", "10:30"), window(2, "10:30", "11:00"), window(2, "13:00", "14:00")));

        // 9:00–10:30 接 10:30–11:00 銜接得上,13:00 前面隔著空檔所以不行。
        assertThat(bookings.slots(page, TUESDAY, TUESDAY, 2)).singleElement().satisfies(s -> {
            assertThat(s.start().toLocalTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(s.end().toLocalTime()).isEqualTo(LocalTime.of(11, 0));
        });
        assertThat(bookings.slots(page, TUESDAY, TUESDAY, 3)).isEmpty();

        Booking booking = bookings.book(page.getSlug(), TUESDAY.atTime(9, 0), 2, "名", "a@example.com", null);
        assertThat(booking.getSlotCount()).isEqualTo(2);
    }

    @Test
    void overlappingPointsOnTheSameDayAreRejectedButDifferentDaysMayShareTimes() {
        owner = users.register("f3@example.com", "secret-pass", "主人", UserRole.CREATOR);
        calendarId = calendars.calendarList(owner.getId()).getFirst().getCalendar().getId();

        assertThatThrownBy(() -> bookings.createPage(owner.getId(), new PageCommand(calendarId, "t", null, 2, 14, true,
                List.of(window(1, "09:00", "11:00"), window(1, "10:30", "12:00")))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("重疊");
        // 週一與週二同一時間各一個點是正常的;剛好接在一起(11:00 結束、11:00 開始)也不算重疊。
        assertThat(bookings.createPage(owner.getId(), new PageCommand(calendarId, "ok", null, 2, 14, true,
                List.of(window(1, "09:00", "11:00"), window(1, "11:00", "12:00"), window(2, "09:00", "11:00")))))
                .isNotNull();
    }

    @Test
    void dateModeOnlyOpensThePickedDatesAndKeepsTheWeeklySettings() {
        BookingPage page = newPage("d1@example.com");
        LocalDate nextMonday = MONDAY.plusDays(7);
        List<BookingDateWindow> dates = List.of(
                new BookingDateWindow(TUESDAY, LocalTime.of(14, 0), LocalTime.of(14, 30)),
                new BookingDateWindow(TUESDAY, LocalTime.of(16, 0), LocalTime.of(17, 0)),
                new BookingDateWindow(nextMonday, LocalTime.of(8, 0), LocalTime.of(9, 0)));
        List<BookingWindow> weekly = page.getWindows().stream().toList();

        bookings.updatePage(page.getId(), owner.getId(), new PageCommand(calendarId, "諮詢", null, 2, 14, true,
                weekly, 4, ScheduleMode.DATES, dates));

        assertThat(startTimes(page, TUESDAY)).containsExactly(LocalTime.of(14, 0), LocalTime.of(16, 0));
        assertThat(startTimes(page, nextMonday)).containsExactly(LocalTime.of(8, 0));
        // 每週模式本來會開放的日子(週三)在日期模式下沒有任何預約點。
        assertThat(startTimes(page, MONDAY.plusDays(2))).isEmpty();
        assertThat(page.getWindows()).hasSize(15); // 每週設定仍保留

        Booking booking = bookings.book(page.getSlug(), TUESDAY.atTime(16, 0), "名", "a@example.com", null);
        assertThat(booking.getEndAt()).isEqualTo(booking.getStartAt().plusSeconds(3600));

        // 切回每週模式:日期設定還在,但不再產生時段;每週的預約點回來了。
        bookings.updatePage(page.getId(), owner.getId(), new PageCommand(calendarId, "諮詢", null, 2, 14, true,
                weekly, 4, ScheduleMode.WEEKLY, dates));
        assertThat(startTimes(page, TUESDAY)).containsExactly(LocalTime.of(9, 0), LocalTime.of(10, 0), LocalTime.of(11, 0));
        assertThat(page.getDateWindows()).hasSize(3);
    }

    @Test
    void theChosenModeMustHaveAtLeastOnePoint() {
        BookingPage page = newPage("d2@example.com");
        List<BookingWindow> weekly = page.getWindows().stream().toList();

        // 選了指定日期卻沒挑任何日期。
        assertThatThrownBy(() -> bookings.updatePage(page.getId(), owner.getId(), new PageCommand(
                calendarId, "t", null, 2, 14, true, weekly, 4, ScheduleMode.DATES, List.of())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("日期");
        // 選了每週固定卻沒有任何預約點(只有日期那邊有資料)。
        assertThatThrownBy(() -> bookings.updatePage(page.getId(), owner.getId(), new PageCommand(
                calendarId, "t", null, 2, 14, true, List.of(), 4, ScheduleMode.WEEKLY,
                List.of(new BookingDateWindow(TUESDAY, LocalTime.of(9, 0), LocalTime.of(10, 0))))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void datePointsAreValidatedLikeWeeklyOnes() {
        BookingPage page = newPage("d3@example.com");
        List<BookingWindow> weekly = page.getWindows().stream().toList();

        List<List<BookingDateWindow>> bad = List.of(
                List.of(new BookingDateWindow(null, LocalTime.of(9, 0), LocalTime.of(10, 0))),
                List.of(new BookingDateWindow(TUESDAY, LocalTime.of(10, 0), LocalTime.of(9, 0))),
                List.of(new BookingDateWindow(TUESDAY, LocalTime.of(9, 0), LocalTime.of(11, 0)),
                        new BookingDateWindow(TUESDAY, LocalTime.of(10, 0), LocalTime.of(12, 0))));
        for (List<BookingDateWindow> dates : bad) {
            assertThatThrownBy(() -> bookings.updatePage(page.getId(), owner.getId(), new PageCommand(
                    calendarId, "t", null, 2, 14, true, weekly, 4, ScheduleMode.DATES, dates)))
                    .as(dates.toString()).isInstanceOf(IllegalArgumentException.class);
        }
    }
}