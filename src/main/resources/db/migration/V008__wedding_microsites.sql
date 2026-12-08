CREATE TABLE wedding_microsites (
    invitation_id BIGINT NOT NULL PRIMARY KEY,
    slug VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    draft_json JSON NOT NULL,
    schema_version SMALLINT NOT NULL DEFAULT 1,
    version BIGINT NOT NULL,
    active_publication CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_microsite_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
    CONSTRAINT uk_microsite_slug UNIQUE (slug),
    CONSTRAINT chk_microsite_draft CHECK (schema_version = 1 AND version > 0 AND JSON_STORAGE_SIZE(draft_json) <= 65536)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE wedding_microsite_publications (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    invitation_id BIGINT NOT NULL,
    site_version BIGINT NOT NULL,
    idempotency_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    public_json JSON NOT NULL,
    schema_version SMALLINT NOT NULL DEFAULT 1,
    card_version VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    video_job_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    video_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    published_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_microsite_publication_site FOREIGN KEY (invitation_id) REFERENCES wedding_microsites(invitation_id),
    CONSTRAINT fk_microsite_card_version FOREIGN KEY (card_version) REFERENCES invitation_asset_versions(id),
    CONSTRAINT fk_microsite_video_asset FOREIGN KEY (video_job_id) REFERENCES cinematic_video_assets(job_id),
    CONSTRAINT uk_microsite_publication_scope UNIQUE (invitation_id, id),
    CONSTRAINT uk_microsite_publish_retry UNIQUE (invitation_id, idempotency_key),
    CONSTRAINT chk_microsite_publication CHECK (site_version > 1 AND schema_version = 1
        AND JSON_STORAGE_SIZE(public_json) <= 65536 AND ((video_job_id IS NULL) = (video_digest IS NULL)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE wedding_microsites ADD CONSTRAINT fk_microsite_active_publication
    FOREIGN KEY (invitation_id, active_publication) REFERENCES wedding_microsite_publications(invitation_id, id);
