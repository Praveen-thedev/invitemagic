ALTER TABLE wedding_events ADD COLUMN ceremony_schedule_version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE wedding_ceremonies (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    wedding_event_id BIGINT NOT NULL,
    ceremony_type VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(150) NOT NULL,
    ceremony_date DATE NOT NULL,
    start_time TIME NULL,
    end_time TIME NULL,
    venue_name VARCHAR(255) NULL,
    venue_address VARCHAR(500) NULL,
    city VARCHAR(150) NULL,
    map_url VARCHAR(2048) NULL,
    dress_code VARCHAR(150) NULL,
    description TEXT NULL,
    theme_code VARCHAR(50) CHARACTER SET ascii COLLATE ascii_bin NULL,
    display_order INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT fk_ceremony_wedding FOREIGN KEY (wedding_event_id) REFERENCES wedding_events(id),
    CONSTRAINT uk_ceremony_wedding_order UNIQUE (wedding_event_id, display_order),
    CONSTRAINT chk_ceremony_type CHECK (ceremony_type IN
        ('ENGAGEMENT','MEHENDI','HALDI','TILAK','SANGEET','WEDDING','RECEPTION','CUSTOM')
        AND CHAR_LENGTH(ceremony_type) = CHAR_LENGTH(RTRIM(ceremony_type))),
    CONSTRAINT chk_ceremony_title CHECK (CHAR_LENGTH(TRIM(title)) > 0),
    CONSTRAINT chk_ceremony_order CHECK (display_order >= 0),
    CONSTRAINT chk_ceremony_times CHECK (
        (start_time IS NULL OR (start_time >= '00:00:00' AND start_time < '24:00:00'))
        AND (end_time IS NULL OR (start_time IS NOT NULL AND end_time > start_time AND end_time < '24:00:00')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
