CREATE TABLE invitation_studio_drafts (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    customer_id BIGINT NOT NULL,
    schema_version SMALLINT NOT NULL DEFAULT 1,
    revision BIGINT NOT NULL DEFAULT 0,
    step VARCHAR(16) NOT NULL DEFAULT 'design',
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    payload JSON NOT NULL,
    preview_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    submission_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    invitation_id BIGINT,
    event_mapping JSON,
    video_job_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_studio_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT fk_studio_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
    CONSTRAINT uk_studio_invitation UNIQUE (invitation_id),
    CONSTRAINT uk_studio_owner_key UNIQUE (customer_id, submission_key),
    CONSTRAINT chk_studio_status CHECK (status IN ('DRAFT','SUBMITTING','SUBMITTED','DISCARDED')),
    CONSTRAINT chk_studio_schema CHECK (schema_version = 1 AND revision >= 0),
    CONSTRAINT chk_studio_payload CHECK (JSON_TYPE(payload) = 'OBJECT'),
    CONSTRAINT chk_studio_submission CHECK (
        (status IN ('DRAFT','DISCARDED') AND submission_key IS NULL AND invitation_id IS NULL AND video_job_id IS NULL)
        OR (status = 'SUBMITTING' AND submission_key IS NOT NULL AND video_job_id IS NULL)
        OR (status = 'SUBMITTED' AND submission_key IS NOT NULL AND invitation_id IS NOT NULL)
    ),
    INDEX ix_studio_customer_updates (customer_id, updated_at DESC, id)
);
