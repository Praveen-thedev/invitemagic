package com.invitemagic.messaging;

import com.invitemagic.invitation.Invitation;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "invitation_messages")
class InvitationMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invitation_id", nullable = false, updatable = false)
    private Invitation invitation;

    @Column(nullable = false, updatable = false, length = 7)
    private String language;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 11)
    private MessageTone tone;

    @Column(nullable = false, columnDefinition = "text")
    private String caption;

    @Column(length = 81)
    private String hashtag;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected InvitationMessage() {}

    InvitationMessage(Invitation invitation, MessageLanguage language, MessageTone tone, String caption, String hashtag) {
        this.invitation = invitation;
        this.language = language.code();
        update(tone, caption, hashtag);
    }

    void update(MessageTone tone, String caption, String hashtag) {
        this.tone = tone;
        this.caption = caption;
        this.hashtag = hashtag;
    }

    @PrePersist
    private void initializeTimestamps() {
        touch();
        createdAt = updatedAt;
    }

    @PreUpdate
    private void touch() {
        updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    long version() { return version; }

    InvitationMessageDtos.Saved response() {
        return new InvitationMessageDtos.Saved(id, language, tone.name(), caption, hashtag,
                MessageText.shareText(caption, hashtag), createdAt, updatedAt, version);
    }
}
