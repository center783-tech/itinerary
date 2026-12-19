package app.itinerary.calendar;

import app.itinerary.user.AppUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "calendar")
public class Calendar {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String color;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id")
    private AppUser owner;

    @Column(name = "is_personal", nullable = false)
    private boolean personal;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Calendar() {
    }

    public Calendar(String name, String color, AppUser owner, boolean personal) {
        this.name = name;
        this.color = color;
        this.owner = owner;
        this.personal = personal;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }
    public AppUser getOwner() { return owner; }
    public boolean isPersonal() { return personal; }
    public Instant getCreatedAt() { return createdAt; }
}
