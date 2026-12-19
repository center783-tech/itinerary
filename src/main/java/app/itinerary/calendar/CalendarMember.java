package app.itinerary.calendar;

import app.itinerary.user.AppUser;
import jakarta.persistence.Column;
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
import jakarta.persistence.UniqueConstraint;

/** One user's access to one calendar, and how that user shows it. */
@Entity
@Table(name = "calendar_member",
        uniqueConstraints = @UniqueConstraint(columnNames = {"calendar_id", "user_id"}))
public class CalendarMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "calendar_id")
    private Calendar calendar;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private AppUser user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CalendarRole role;

    @Column(nullable = false)
    private boolean visible = true;

    @Column(name = "color_override")
    private String colorOverride;

    protected CalendarMember() {
    }

    public CalendarMember(Calendar calendar, AppUser user, CalendarRole role) {
        this.calendar = calendar;
        this.user = user;
        this.role = role;
    }

    public Long getId() { return id; }
    public Calendar getCalendar() { return calendar; }
    public AppUser getUser() { return user; }
    public CalendarRole getRole() { return role; }
    public void setRole(CalendarRole role) { this.role = role; }
    public boolean isVisible() { return visible; }
    public void setVisible(boolean visible) { this.visible = visible; }
    public String getColorOverride() { return colorOverride; }
    public void setColorOverride(String colorOverride) { this.colorOverride = colorOverride; }

    /** The colour this member sees the calendar in. */
    public String getDisplayColor() {
        return colorOverride != null ? colorOverride : calendar.getColor();
    }
}
