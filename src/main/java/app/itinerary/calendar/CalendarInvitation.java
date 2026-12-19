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
import java.time.Instant;

/** An offer to join a calendar, waiting for the person with this email to accept it. */
@Entity
@Table(name = "calendar_invitation",
        uniqueConstraints = @UniqueConstraint(columnNames = {"calendar_id", "email"}))
public class CalendarInvitation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "calendar_id")
    private Calendar calendar;

    @Column(nullable = false)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CalendarRole role;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invited_by")
    private AppUser invitedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected CalendarInvitation() {
    }

    public CalendarInvitation(Calendar calendar, String email, CalendarRole role, AppUser invitedBy) {
        this.calendar = calendar;
        this.email = email;
        this.role = role;
        this.invitedBy = invitedBy;
    }

    public Long getId() { return id; }
    public Calendar getCalendar() { return calendar; }
    public String getEmail() { return email; }
    public CalendarRole getRole() { return role; }
    public void setRole(CalendarRole role) { this.role = role; }
    public AppUser getInvitedBy() { return invitedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
