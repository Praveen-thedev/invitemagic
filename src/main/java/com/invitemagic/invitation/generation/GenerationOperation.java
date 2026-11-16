package com.invitemagic.invitation.generation;

import com.invitemagic.invitation.Invitation;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name="invitation_generation_operations", uniqueConstraints={
        @UniqueConstraint(name="uk_generation_customer_key", columnNames={"customer_id","key_hash"})})
public class GenerationOperation {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="customer_id",nullable=false) private Long customerId;
    @Column(name="key_hash",nullable=false,length=64) private String keyHash;
    @Column(name="request_fingerprint",nullable=false,length=64) private String fingerprint;
    @OneToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="invitation_id",nullable=false,unique=true) private Invitation invitation;
    @Column(nullable=false,length=20) private String state;
    @Column(name="attempt_token",nullable=false,length=36) private String token;
    @Column(nullable=false) private int attempts;
    @Column(name="lease_until",nullable=false) private Instant leaseUntil;
    @Column(name="retry_after") private Instant retryAfter;
    @Column(name="last_error",length=40) private String lastError;
    @Column(name="created_at",nullable=false) private Instant createdAt;
    @Column(name="updated_at",nullable=false) private Instant updatedAt;
    protected GenerationOperation() {}
    GenerationOperation(Long customer, String key, String fingerprint, Invitation invitation, Instant now, int leaseSeconds) {
        customerId=customer; keyHash=key; this.fingerprint=fingerprint; this.invitation=invitation;
        createdAt=now; claim(now,leaseSeconds);
    }
    void claim(Instant now,int seconds) {
        state="PROCESSING"; token=UUID.randomUUID().toString(); attempts++;
        leaseUntil=now.plusSeconds(seconds); updatedAt=now; retryAfter=null; lastError=null;
        invitation.setStatus("PROCESSING");
    }
    void renew(Instant now,int seconds) { leaseUntil=now.plusSeconds(seconds); updatedAt=now; }
    void complete(Instant now) { state="GENERATED"; updatedAt=now; retryAfter=null; lastError=null; }
    void fail(Instant now,int backoff) {
        state="FAILED"; invitation.setStatus("FAILED"); updatedAt=now;
        retryAfter=now.plusSeconds(backoff); lastError="RENDER_OR_STORAGE";
    }
    void exhausted(Instant now) { fail(now,0); lastError="ATTEMPT_LIMIT"; }
    public Long getId() { return id; }
    public Long getCustomerId() { return customerId; }
    public String getFingerprint() { return fingerprint; }
    public Invitation getInvitation() { return invitation; }
    public String getState() { return state; }
    public String getToken() { return token; }
    public int getAttempts() { return attempts; }
    public Instant getLeaseUntil() { return leaseUntil; }
    public Instant getRetryAfter() { return retryAfter; }
}
