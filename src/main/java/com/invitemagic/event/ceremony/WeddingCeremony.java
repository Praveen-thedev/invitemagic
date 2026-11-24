package com.invitemagic.event.ceremony;

import com.invitemagic.event.WeddingEvent;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "wedding_ceremonies")
class WeddingCeremony {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "wedding_event_id", nullable = false, updatable = false)
    private WeddingEvent wedding;

    @Embedded
    private CeremonyFields fields;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private long version;

    protected WeddingCeremony() {}

    WeddingCeremony(WeddingEvent wedding, CeremonyFields fields, int displayOrder) {
        this.wedding = wedding;
        this.fields = fields;
        this.displayOrder = displayOrder;
    }

    Long id() { return id; }
    long version() { return version; }
    int order() { return displayOrder; }
    CeremonyFields fields() { return fields; }
    void edit(CeremonyFields details) { fields = details; }
    void moveTo(int order) { displayOrder = order; }

    @PrePersist
    private void initialize() {
        touch();
        createdAt = updatedAt;
    }

    @PreUpdate
    private void touch() {
        updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    CeremonyDtos.Item toDto() {
        return new CeremonyDtos.Item(id, fields.type().name(), fields.title(), fields.date(),
                fields.start() == null ? null : fields.start().toString(),
                fields.end() == null ? null : fields.end().toString(),
                fields.venue(), fields.address(), fields.city(), fields.map(), fields.dress(),
                fields.description(), fields.theme(), displayOrder, createdAt, updatedAt, version);
    }
}
