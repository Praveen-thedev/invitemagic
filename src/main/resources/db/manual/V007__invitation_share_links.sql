CREATE TABLE IF NOT EXISTS invitation_share_links (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 invitation_id BIGINT NOT NULL,
 token_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 created_at DATETIME(6) NOT NULL,
 expires_at DATETIME(6) NULL,
 revoked_at DATETIME(6) NULL,
 created_by_user_id BIGINT NOT NULL,
 CONSTRAINT uk_share_token UNIQUE (token_hash),
 INDEX ix_share_invitation (invitation_id, revoked_at, expires_at),
 CONSTRAINT fk_share_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
 CONSTRAINT fk_share_actor FOREIGN KEY (created_by_user_id) REFERENCES user_accounts(id)
);
