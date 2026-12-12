ALTER TABLE invitation_studio_drafts ADD COLUMN billing_required BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE invitations
    ADD COLUMN billing_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN billing_project CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD CONSTRAINT fk_invitation_billing_project FOREIGN KEY (billing_project) REFERENCES invitation_studio_drafts(id),
    ADD CONSTRAINT uq_invitation_billing_project UNIQUE (billing_project);

CREATE TABLE billing_orders (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    draft_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    customer_id BIGINT NOT NULL,
    provider VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    provider_order VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    package_code VARCHAR(16) NOT NULL,
    package_version INT NOT NULL,
    amount BIGINT NOT NULL CHECK (amount BETWEEN 100 AND 100000000),
    currency CHAR(3) NOT NULL CHECK (currency = 'INR'),
    benefits INT NOT NULL,
    hosting_days INT NOT NULL,
    state VARCHAR(20) NOT NULL CHECK (state IN ('CREATED','CHECKOUT_READY','PENDING','PAID','REVIEW_REQUIRED')),
    review_reason VARCHAR(32) NULL,
    settled_payment VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    polls INT NOT NULL DEFAULT 0,
    next_check DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    paid_at DATETIME(6) NULL,
    CONSTRAINT fk_billing_order_draft FOREIGN KEY (draft_id) REFERENCES invitation_studio_drafts(id),
    CONSTRAINT fk_billing_order_owner FOREIGN KEY (customer_id) REFERENCES customers(id),
    UNIQUE (draft_id), UNIQUE (provider,provider_order),
    INDEX ix_billing_reconcile (provider,next_check,id), INDEX ix_billing_history (customer_id,created_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE billing_order_keys (
    customer_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (customer_id,request_key),
    CONSTRAINT fk_billing_key_owner FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT fk_billing_key_order FOREIGN KEY (order_id) REFERENCES billing_orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE billing_attempts (
    provider VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payment_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state VARCHAR(16) NOT NULL,
    amount_refunded BIGINT NOT NULL DEFAULT 0,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (provider,payment_id), INDEX (order_id),
    CONSTRAINT fk_billing_attempt_order FOREIGN KEY (order_id) REFERENCES billing_orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE billing_refund_observations (
    provider VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payment_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount_refunded BIGINT NOT NULL,
    observed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (provider,payment_id,amount_refunded),
    CONSTRAINT fk_billing_refund_attempt FOREIGN KEY (provider,payment_id) REFERENCES billing_attempts(provider,payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE billing_grants (
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    capability VARCHAR(24) NOT NULL,
    expires_at DATETIME(6) NULL,
    PRIMARY KEY (order_id,capability),
    CONSTRAINT fk_billing_grant_order FOREIGN KEY (order_id) REFERENCES billing_orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE billing_webhook_inbox (
    provider VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    provider_order VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    payment_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state VARCHAR(12) NOT NULL DEFAULT 'NEW',
    tries INT NOT NULL DEFAULT 0,
    next_check DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (provider,event_id), INDEX ix_billing_inbox_due (provider,next_check,event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

