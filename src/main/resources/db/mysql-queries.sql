
CREATE DATABASE invitemagic
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE invitemagic;

CREATE TABLE customers (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    phone_number VARCHAR(20) NOT NULL UNIQUE,
    customer_name VARCHAR(150),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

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
);

CREATE TABLE templates (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    template_code VARCHAR(80) NOT NULL UNIQUE,
    template_name VARCHAR(150) NOT NULL,
    category VARCHAR(40) NOT NULL DEFAULT 'WEDDING',
    active BOOLEAN NOT NULL DEFAULT TRUE
);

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
);

INSERT INTO templates (template_code, template_name)
VALUES ('ROYAL_GOLD', 'Royal Gold Wedding');
