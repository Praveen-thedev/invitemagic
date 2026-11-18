ALTER TABLE invitations
    ADD COLUMN language VARCHAR(2) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'en',
    ADD CONSTRAINT chk_invitation_language CHECK (language IN ('en', 'hi'));
