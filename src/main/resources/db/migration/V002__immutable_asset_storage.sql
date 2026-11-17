-- Additive, apply-once migration for review. Do not apply to an existing environment without approval.
-- Historic paths are retained verbatim; this script does not copy files, backfill rows or enable cleanup.
ALTER TABLE invitations ADD COLUMN png_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NULL,
 ADD COLUMN pdf_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NULL,
 ADD INDEX ix_invitation_png_key (png_key), ADD INDEX ix_invitation_pdf_key (pdf_key);
CREATE TABLE invitation_asset_versions (
 id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
 invitation_id BIGINT NULL,
 customer_id BIGINT NULL,
 generation_operation_id BIGINT NULL,
 state VARCHAR(20) NOT NULL,
 reserved_bytes BIGINT NOT NULL,
 png_length BIGINT NULL,
 pdf_length BIGINT NULL,
 png_sha256 VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
 pdf_sha256 VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
 source_directory VARCHAR(500) NULL,
 created_at DATETIME(6) NOT NULL,
 retired_at DATETIME(6) NULL,
 CONSTRAINT fk_asset_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
 CONSTRAINT fk_asset_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
 CONSTRAINT fk_asset_generation FOREIGN KEY (generation_operation_id) REFERENCES invitation_generation_operations(id),
 CONSTRAINT chk_asset_state CHECK (state IN ('PREPARING','PUBLISHED','RETIRED','DELETING','DELETED')),
 CONSTRAINT chk_asset_size CHECK (reserved_bytes>=0),
 INDEX ix_asset_customer (customer_id,state), INDEX ix_asset_retention (state,retired_at,id),
 INDEX ix_asset_source (source_directory)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE asset_maintenance_audit (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 version_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 action VARCHAR(30) NOT NULL,
 approval_reference VARCHAR(100) NOT NULL,
 bytes_reclaimed BIGINT NOT NULL DEFAULT 0,
 created_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
