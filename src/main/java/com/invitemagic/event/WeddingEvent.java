
package com.invitemagic.event;

import com.invitemagic.customer.Customer;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "wedding_events")
public class WeddingEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "event_type", nullable = false)
    private String eventType = "WEDDING";

    @Column(name = "bride_name", nullable = false)
    private String brideName;

    @Column(name = "groom_name", nullable = false)
    private String groomName;

    @Column(name = "wedding_date", nullable = false)
    private LocalDate weddingDate;

    @Column(nullable = false)
    private String venue;

    private String city;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "ceremony_schedule_version", nullable = false, insertable = false, updatable = false)
    private long ceremonyScheduleVersion;

    protected WeddingEvent() {}

    public WeddingEvent(
            Customer customer,
            String brideName,
            String groomName,
            LocalDate weddingDate,
            String venue,
            String city) {
        this.customer = customer;
        this.brideName = brideName;
        this.groomName = groomName;
        this.weddingDate = weddingDate;
        this.venue = venue;
        this.city = city;
    }

    public long getCeremonyScheduleVersion() { return ceremonyScheduleVersion; }
    public Long getId() { return id; }
    public Customer getCustomer() { return customer; }
    public String getBrideName() { return brideName; }
    public String getGroomName() { return groomName; }
    public LocalDate getWeddingDate() { return weddingDate; }
    public String getVenue() { return venue; }
    public String getCity() { return city; }
}

