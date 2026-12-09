CREATE TABLE billing_projects (
    draft_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    customer_id BIGINT NOT NULL,
    UNIQUE KEY uk_billing_project_owner (draft_id, customer_id),
    FOREIGN KEY (draft_id) REFERENCES invitation_studio_drafts(id),
    FOREIGN KEY (customer_id) REFERENCES customers(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE billing_orders (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    draft_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    customer_id BIGINT NOT NULL,
    package_code VARCHAR(20) NOT NULL,
    package_version INT NOT NULL,
    amount BIGINT NOT NULL CHECK (amount > 0),
    currency CHAR(3) NOT NULL CHECK (currency = 'INR'),
    benefits VARCHAR(150) NOT NULL,
    hosting_days INT NOT NULL CHECK (hosting_days >= 0),
    provider VARCHAR(20) NOT NULL DEFAULT 'RAZORPAY',
    provider_mode VARCHAR(8) NOT NULL DEFAULT 'TEST' CHECK (provider_mode = 'TEST'),
    provider_order VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    status VARCHAR(20) NOT NULL CHECK (status IN ('CREATING','CHECKOUT_READY','PENDING','PAID','REVIEW_REQUIRED')),
    accepted_payment VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    review_reason VARCHAR(40),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    paid_at DATETIME(6),
    next_check_at DATETIME(6),
    checks INT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_billing_one_order (draft_id),
    UNIQUE KEY uk_billing_order_owner (id, customer_id),
    UNIQUE KEY uk_billing_provider_order (provider, provider_mode, provider_order),
    KEY ix_billing_orders_due (next_check_at, id),
    KEY ix_billing_history (customer_id, created_at, id),
    FOREIGN KEY (draft_id, customer_id) REFERENCES billing_projects(draft_id, customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE billing_requests (
    customer_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fingerprint VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (customer_id, request_key),
    FOREIGN KEY (order_id, customer_id) REFERENCES billing_orders(id, customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE billing_payments (
    provider VARCHAR(20) NOT NULL DEFAULT 'RAZORPAY',
    provider_mode VARCHAR(8) NOT NULL DEFAULT 'TEST' CHECK (provider_mode = 'TEST'),
    payment_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount BIGINT NOT NULL CHECK (amount >= 0),
    currency CHAR(3) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('CREATED','AUTHORIZED','CAPTURED','FAILED','REFUNDED')),
    observed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (provider, provider_mode, payment_id),
    KEY ix_billing_attempts (order_id),
    FOREIGN KEY (order_id) REFERENCES billing_orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE billing_refund_observations (
    provider VARCHAR(20) NOT NULL DEFAULT 'RAZORPAY',
    provider_mode VARCHAR(8) NOT NULL DEFAULT 'TEST' CHECK (provider_mode = 'TEST'),
    payment_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    cumulative_amount BIGINT NOT NULL CHECK (cumulative_amount > 0),
    observed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (provider, provider_mode, payment_id, cumulative_amount),
    FOREIGN KEY (provider, provider_mode, payment_id) REFERENCES billing_payments(provider, provider_mode, payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE billing_grants (
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    capability VARCHAR(20) NOT NULL,
    expires_at DATETIME(6),
    PRIMARY KEY (order_id, capability),
    FOREIGN KEY (order_id) REFERENCES billing_orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE billing_webhooks (
    provider VARCHAR(20) NOT NULL DEFAULT 'RAZORPAY',
    provider_mode VARCHAR(8) NOT NULL DEFAULT 'TEST' CHECK (provider_mode = 'TEST'),
    event_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    provider_order VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    payment_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PROCESSED','REVIEW')),
    received_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    next_check_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    checks INT NOT NULL DEFAULT 0,
    PRIMARY KEY (provider, provider_mode, event_id),
    UNIQUE KEY uk_billing_webhook_body (provider, provider_mode, payload_digest),
    KEY ix_billing_webhook_due (status, next_check_at, event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
