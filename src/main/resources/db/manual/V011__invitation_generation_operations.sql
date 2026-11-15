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
);
