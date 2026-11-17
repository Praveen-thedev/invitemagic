-- Canonical schema through manual V011. Schema only; no catalog/customer seed data.
CREATE TABLE customers (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    phone_number VARCHAR(20) NOT NULL UNIQUE,
    customer_name VARCHAR(150),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE wedding_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    customer_id BIGINT NOT NULL,
    event_type VARCHAR(40) NOT NULL DEFAULT 'WEDDING',
    bride_name VARCHAR(150) NOT NULL,
    groom_name VARCHAR(150) NOT NULL,
    wedding_date DATE NOT NULL,
    venue VARCHAR(300) NOT NULL,
    city VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_event_customer
        FOREIGN KEY (customer_id) REFERENCES customers(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE templates (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    template_code VARCHAR(80) NOT NULL UNIQUE,
    template_name VARCHAR(150) NOT NULL,
    category VARCHAR(40) NOT NULL DEFAULT 'WEDDING',
    active BOOLEAN NOT NULL DEFAULT TRUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE invitations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    template_id BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL,
    png_path VARCHAR(500),
    pdf_path VARCHAR(500),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_invitation_event
        FOREIGN KEY (event_id) REFERENCES wedding_events(id),
    CONSTRAINT fk_invitation_template
        FOREIGN KEY (template_id) REFERENCES templates(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;


-- Apply once to the existing MySQL database before starting Milestone 6.
-- Additive only: no legacy customer/event/invitation rows are modified or claimed.
CREATE TABLE user_accounts (
    id BIGINT NOT NULL AUTO_INCREMENT,
    login_identifier VARCHAR(190) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(20) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    locked BOOLEAN NOT NULL DEFAULT FALSE,
    customer_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_user_accounts_login UNIQUE (login_identifier),
    CONSTRAINT uk_user_accounts_customer UNIQUE (customer_id),
    CONSTRAINT fk_user_accounts_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT chk_user_accounts_role CHECK (role IN ('CUSTOMER', 'ADMIN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE invitation_share_links (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 invitation_id BIGINT NOT NULL,
 token_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 created_at DATETIME(6) NOT NULL,
 expires_at DATETIME(6) NULL,
 revoked_at DATETIME(6) NULL,
 created_by_user_id BIGINT NOT NULL,
 CONSTRAINT uk_share_token UNIQUE (token_hash),
 INDEX ix_share_invitation (invitation_id, revoked_at, expires_at),
 CONSTRAINT fk_share_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
 CONSTRAINT fk_share_actor FOREIGN KEY (created_by_user_id) REFERENCES user_accounts(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE invitation_rsvp_settings (
 invitation_id BIGINT NOT NULL PRIMARY KEY,
 enabled BOOLEAN NOT NULL DEFAULT FALSE,
 deadline DATETIME(6) NULL,
 max_party_size INT NOT NULL DEFAULT 5,
 CONSTRAINT fk_rsvp_settings_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
 CONSTRAINT chk_rsvp_max CHECK (max_party_size BETWEEN 1 AND 20)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE invitation_rsvps (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Apply once after V008. Existing rows retain NULL without guessed deduplication/backfill.
ALTER TABLE invitation_rsvps ADD COLUMN submission_key_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL;
CREATE UNIQUE INDEX uk_rsvp_submission ON invitation_rsvps (invitation_id, submission_key_hash);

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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
ALTER TABLE invitation_share_links ADD COLUMN guest_id BIGINT NULL,
 ADD INDEX ix_share_guest (guest_id),
 ADD CONSTRAINT fk_share_guest FOREIGN KEY (guest_id) REFERENCES invitation_guests(id);
ALTER TABLE invitation_rsvps ADD COLUMN guest_id BIGINT NULL,
 ADD CONSTRAINT uk_rsvp_guest UNIQUE (guest_id),
 ADD CONSTRAINT fk_rsvp_guest FOREIGN KEY (guest_id) REFERENCES invitation_guests(id);

-- Additive migration for review. Apply ONCE, with approval, before deploying Task 3.
-- No legacy invitation/event/customer rows are modified. No automatic migration runner.
CREATE TABLE invitation_generation_operations (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 customer_id BIGINT NOT NULL,
 key_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_fingerprint VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 invitation_id BIGINT NOT NULL,
 state VARCHAR(20) NOT NULL,
 attempt_token VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 attempts INT NOT NULL,
 lease_until DATETIME(6) NOT NULL,
 retry_after DATETIME(6) NULL,
 last_error VARCHAR(40) NULL,
 created_at DATETIME(6) NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 CONSTRAINT uk_generation_customer_key UNIQUE (customer_id,key_hash),
 CONSTRAINT uk_generation_invitation UNIQUE (invitation_id),
 CONSTRAINT fk_generation_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
 CONSTRAINT fk_generation_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
 CONSTRAINT chk_generation_state CHECK (state IN ('PROCESSING','GENERATED','FAILED')),
 CONSTRAINT chk_generation_attempts CHECK (attempts >= 1),
 INDEX ix_generation_recovery (state,lease_until,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
