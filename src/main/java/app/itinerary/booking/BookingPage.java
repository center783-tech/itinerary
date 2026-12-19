package app.itinerary.booking;

import app.itinerary.calendar.Calendar;
import app.itinerary.user.AppUser;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

/**
 * 一個公開預約頁,類似 Google 日曆的「預約時間表」。任何知道網址(slug)的人都能在
 * 可預約的時段裡挑一個;預約成功後會在 {@code calendar} 上建立一筆活動。
 */
@Entity
@Table(name = "booking_page")
public class BookingPage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id")
    private AppUser owner;

    /** 預約成功時,活動會建在這個行事曆上。 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "calendar_id")
    private Calendar calendar;

    /** 網址上的隨機代號,不好猜,所以知道網址的人才找得到這個頁面。 */
    @Column(nullable = false, unique = true)
    private String slug;

    @Column(nullable = false)
    private String title;

    private String description;

    /** 見面或活動的地點,可留空。預約成立時會寫進行事曆活動的地點欄。 */
    @Column(length = 200)
    private String location;

    /** 至少要提前幾小時預約,避免對方臨時就跳出來。 */
    @Column(name = "notice_hours", nullable = false)
    private int noticeHours;

    /** 最多開放到幾天後。 */
    @Column(name = "days_ahead", nullable = false)
    private int daysAhead;

    /** 舊設定「一次最多連續預約幾個預約點」,已不再使用(預約一律一次一個預約點),欄位保留以免破壞性遷移。 */
    @Column(name = "max_slots", nullable = false)
    private int maxSlots = 4;

    /** 每個帳號在這個預約頁最多能有幾筆尚未結束的預約。 */
    @Column(name = "per_user_limit", nullable = false)
    private int perUserLimit = 1;

    @Column(nullable = false)
    private boolean enabled = true;

    /** 所有帳號(包含之後新增的)都是共用編輯者。只有建立者能切換。 */
    @Column(name = "all_users_edit", nullable = false)
    private boolean allUsersEdit;

    /** 開放方式:每週固定,或指定日期。兩種設定都保留,只有被選到的那一種會產生可預約時段。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_mode", nullable = false, length = 10)
    private ScheduleMode mode = ScheduleMode.WEEKLY;

    // 兩個 List 都是 EAGER:不指定抓取方式的話 Hibernate 會想用同一個 JOIN 一起抓,
    // 兩個 bag 同時 JOIN 會丟 MultipleBagFetchException,所以明確改成各自另外查詢。
    @ElementCollection(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SELECT)
    @CollectionTable(name = "booking_window", joinColumns = @JoinColumn(name = "page_id"))
    private List<BookingWindow> windows = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SELECT)
    @CollectionTable(name = "booking_date_window", joinColumns = @JoinColumn(name = "page_id"))
    private List<BookingDateWindow> dateWindows = new ArrayList<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected BookingPage() {
    }

    public BookingPage(AppUser owner, Calendar calendar, String slug) {
        this.owner = owner;
        this.calendar = calendar;
        this.slug = slug;
    }

    public Long getId() { return id; }
    public AppUser getOwner() { return owner; }
    public Calendar getCalendar() { return calendar; }
    public void setCalendar(Calendar calendar) { this.calendar = calendar; }
    public String getSlug() { return slug; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public int getNoticeHours() { return noticeHours; }
    public void setNoticeHours(int noticeHours) { this.noticeHours = noticeHours; }
    public int getDaysAhead() { return daysAhead; }
    public void setDaysAhead(int daysAhead) { this.daysAhead = daysAhead; }
    public int getMaxSlots() { return maxSlots; }
    public void setMaxSlots(int maxSlots) { this.maxSlots = maxSlots; }
    public int getPerUserLimit() { return perUserLimit; }
    public void setPerUserLimit(int perUserLimit) { this.perUserLimit = perUserLimit; }
    public boolean isEnabled() { return enabled; }
    public boolean isAllUsersEdit() { return allUsersEdit; }
    public void setAllUsersEdit(boolean allUsersEdit) { this.allUsersEdit = allUsersEdit; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public ScheduleMode getMode() { return mode; }
    public void setMode(ScheduleMode mode) { this.mode = mode; }
    public List<BookingWindow> getWindows() { return windows; }
    public List<BookingDateWindow> getDateWindows() { return dateWindows; }
    public Instant getCreatedAt() { return createdAt; }
}
