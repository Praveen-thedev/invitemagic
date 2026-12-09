CREATE TABLE studio_couple_photos (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    draft_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    customer_id BIGINT NOT NULL,
    upload_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    byte_count INT NOT NULL,
    width SMALLINT UNSIGNED NOT NULL,
    height SMALLINT UNSIGNED NOT NULL,
    sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    removed_at DATETIME(6) NULL,
    purged_at DATETIME(6) NULL,
    CONSTRAINT fk_couple_photo_draft FOREIGN KEY (draft_id) REFERENCES invitation_studio_drafts(id),
    CONSTRAINT fk_couple_photo_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT uk_couple_photo_upload UNIQUE (draft_id, upload_key),
    CONSTRAINT chk_couple_photo_bounds CHECK (byte_count BETWEEN 1 AND 2097152 AND width BETWEEN 1 AND 1280 AND height BETWEEN 1 AND 1280),
    INDEX ix_couple_photo_owner (customer_id, removed_at),
    INDEX ix_couple_photo_purge (purged_at, removed_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE invitation_personalizations (
    invitation_id BIGINT NOT NULL PRIMARY KEY,
    photo_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    settings JSON NOT NULL,
    CONSTRAINT fk_personalized_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
    CONSTRAINT fk_personalized_photo FOREIGN KEY (photo_id) REFERENCES studio_couple_photos(id),
    CONSTRAINT chk_personalization_settings CHECK (JSON_STORAGE_SIZE(settings) <= 4096)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
