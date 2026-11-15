package com.invitemagic.invitation;

import com.invitemagic.event.WeddingEvent;
import com.invitemagic.template.InvitationTemplate;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "invitations")
public class Invitation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private WeddingEvent event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "template_id", nullable = false)
    private InvitationTemplate template;

    public InvitationTemplate getTemplate() {
        return template;
    }

    public void setTemplate(InvitationTemplate template) {
        this.template = template;
    }

    @Column(nullable = false)
    private String status;

    public void setId(Long id) {
        this.id = id;
    }

    public WeddingEvent getEvent() {
        return event;
    }

    public void setEvent(WeddingEvent event) {
        this.event = event;
    }

    public void setPngPath(String pngPath) {
        this.pngPath = pngPath;
    }

    public void setPdfPath(String pdfPath) {
        this.pdfPath = pdfPath;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    @Column(name = "png_path")
    private String pngPath;

    @Column(name = "pdf_path")
    private String pdfPath;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Invitation() {}

    public Invitation(WeddingEvent event, InvitationTemplate template) {
        this.event = event;
        this.template = template;
        this.status = "GENERATED";
    }

    public void setFiles(String pngPath, String pdfPath) {
        this.pngPath = pngPath;
        this.pdfPath = pdfPath;
    }

    public Long getId() { return id; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public String getStatus() { return status; }
    public String getPngPath() { return pngPath; }
    public String getPdfPath() { return pdfPath; }
}
