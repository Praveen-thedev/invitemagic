CREATE TABLE IF NOT EXISTS invitation_rsvp_settings (
 invitation_id BIGINT NOT NULL PRIMARY KEY,
 enabled BOOLEAN NOT NULL DEFAULT FALSE,
 deadline DATETIME(6) NULL,
 max_party_size INT NOT NULL DEFAULT 5,
 CONSTRAINT fk_rsvp_settings_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
 CONSTRAINT chk_rsvp_max CHECK (max_party_size BETWEEN 1 AND 20)
);
CREATE TABLE IF NOT EXISTS invitation_rsvps (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 invitation_id BIGINT NOT NULL,
 guest_name VARCHAR(150) NOT NULL,
 response VARCHAR(20) NOT NULL,
 attendee_count INT NOT NULL,
 message VARCHAR(1000) NULL,
 created_at DATETIME(6) NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 INDEX ix_rsvp_invitation_created (invitation_id, created_at, id),
 CONSTRAINT fk_rsvp_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
 CONSTRAINT chk_rsvp_count CHECK ((response='ATTENDING' AND attendee_count BETWEEN 1 AND 20) OR (response IN ('DECLINED','MAYBE') AND attendee_count=0))
);
