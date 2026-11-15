-- Apply once to the existing MySQL database before starting Milestone 6.
-- Additive only: no legacy customer/event/invitation rows are modified or claimed.
CREATE TABLE IF NOT EXISTS user_accounts (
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
);
