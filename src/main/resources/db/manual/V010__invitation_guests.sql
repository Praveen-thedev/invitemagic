CREATE TABLE invitation_guests (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 invitation_id BIGINT NOT NULL,
 guest_name VARCHAR(150) NOT NULL,
 email VARCHAR(190) NULL,
 phone_number VARCHAR(20) NULL,
 household_name VARCHAR(150) NULL,
 invited_seats INT NOT NULL DEFAULT 1,
 deleted BOOLEAN NOT NULL DEFAULT FALSE,
 created_at DATETIME(6) NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 version BIGINT NOT NULL DEFAULT 0,
 INDEX ix_guest_invitation (invitation_id,deleted,id),
 CONSTRAINT fk_guest_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
 CONSTRAINT chk_guest_seats CHECK (invited_seats BETWEEN 1 AND 20)
);
ALTER TABLE invitation_share_links ADD COLUMN guest_id BIGINT NULL,
 ADD INDEX ix_share_guest (guest_id),
 ADD CONSTRAINT fk_share_guest FOREIGN KEY (guest_id) REFERENCES invitation_guests(id);
ALTER TABLE invitation_rsvps ADD COLUMN guest_id BIGINT NULL,
 ADD CONSTRAINT uk_rsvp_guest UNIQUE (guest_id),
 ADD CONSTRAINT fk_rsvp_guest FOREIGN KEY (guest_id) REFERENCES invitation_guests(id);
