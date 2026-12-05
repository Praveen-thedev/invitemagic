CREATE TABLE cinematic_video_admission (
    id TINYINT NOT NULL PRIMARY KEY,
    CONSTRAINT chk_video_admission CHECK (id = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO cinematic_video_admission (id) VALUES (1);

CREATE TABLE cinematic_render_snapshots (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    invitation_id BIGINT NOT NULL,
    schema_version SMALLINT NOT NULL,
    template_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    template_version INT NOT NULL,
    template_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    engine_revision VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload LONGTEXT COLLATE utf8mb4_bin NOT NULL,
    payload_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_video_snapshot_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
    CONSTRAINT uk_video_snapshot_scope UNIQUE (id, invitation_id),
    CONSTRAINT chk_video_snapshot_payload CHECK (schema_version > 0 AND template_version > 0
        AND OCTET_LENGTH(payload) BETWEEN 2 AND 524288 AND JSON_VALID(payload))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE cinematic_render_jobs (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    invitation_id BIGINT NOT NULL,
    owner_customer_id BIGINT NOT NULL,
    snapshot_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    idempotency_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    phase VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    progress TINYINT UNSIGNED NOT NULL DEFAULT 0,
    attempts TINYINT UNSIGNED NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    lease_owner CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    fence BIGINT NOT NULL DEFAULT 0,
    lease_until DATETIME(6) NULL,
    attempt_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    cancel_requested BOOLEAN NOT NULL DEFAULT FALSE,
    failure_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    failure_scene VARCHAR(56) CHARACTER SET ascii COLLATE ascii_bin NULL,
    retryable BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    started_at DATETIME(6) NULL,
    finished_at DATETIME(6) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_video_job_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
    CONSTRAINT fk_video_job_owner FOREIGN KEY (owner_customer_id) REFERENCES customers(id),
    CONSTRAINT fk_video_job_snapshot FOREIGN KEY (snapshot_id, invitation_id) REFERENCES cinematic_render_snapshots(id, invitation_id),
    CONSTRAINT uk_video_request UNIQUE (owner_customer_id, invitation_id, idempotency_key),
    CONSTRAINT uk_video_job_snapshot UNIQUE (snapshot_id),
    CONSTRAINT uk_video_job_attempt UNIQUE (attempt_key),
    INDEX ix_video_due (status, next_attempt_at, id),
    INDEX ix_video_expiry (status, lease_until, id),
    INDEX ix_video_owner_status (owner_customer_id, status),
    INDEX ix_video_history (invitation_id, owner_customer_id, created_at DESC, id DESC),
    CONSTRAINT chk_video_status CHECK (status IN ('QUEUED','RUNNING','COMPLETED','CANCELLED','FAILED')),
    CONSTRAINT chk_video_phase CHECK (phase IN ('WAITING','PREFLIGHT','RENDERING','ENCODING','VERIFYING','PUBLISHING','DONE')),
    CONSTRAINT chk_video_progress CHECK (progress <= 100 AND fence >= 0 AND version >= 0),
    CONSTRAINT chk_video_lease CHECK ((status = 'RUNNING' AND lease_owner IS NOT NULL AND lease_until IS NOT NULL AND attempt_key IS NOT NULL)
        OR (status <> 'RUNNING' AND lease_owner IS NULL AND lease_until IS NULL AND attempt_key IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE cinematic_video_assets (
    job_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    storage_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    byte_count BIGINT NOT NULL,
    sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    duration_ms INT NOT NULL,
    frame_count INT NOT NULL,
    width SMALLINT NOT NULL,
    height SMALLINT NOT NULL,
    fps SMALLINT NOT NULL,
    video_codec VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    audio_codec VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_video_asset_job FOREIGN KEY (job_id) REFERENCES cinematic_render_jobs(id),
    CONSTRAINT uk_video_asset_key UNIQUE (storage_key),
    CONSTRAINT chk_video_asset_profile CHECK (byte_count BETWEEN 1 AND 104857600
        AND duration_ms > 0 AND frame_count > 0 AND width = 1080 AND height = 1920 AND fps = 30
        AND video_codec = 'h264' AND (audio_codec IS NULL OR audio_codec = 'aac'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
