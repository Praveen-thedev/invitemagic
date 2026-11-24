CREATE TABLE invitation_messages (
    id BIGINT NOT NULL AUTO_INCREMENT,
    invitation_id BIGINT NOT NULL,
    language VARCHAR(7) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    tone VARCHAR(11) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    caption TEXT NOT NULL,
    hashtag VARCHAR(81) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_invitation_message_invitation FOREIGN KEY (invitation_id) REFERENCES invitations(id),
    CONSTRAINT uk_invitation_message_language UNIQUE (invitation_id, language),
    CONSTRAINT chk_invitation_message_language CHECK (language IN ('en','hi','hi-Latn') AND CHAR_LENGTH(language) = CHAR_LENGTH(RTRIM(language))),
    CONSTRAINT chk_invitation_message_tone CHECK (tone IN ('ROMANTIC','ROYAL','TRADITIONAL','SIMPLE')
        AND CHAR_LENGTH(tone) = CHAR_LENGTH(RTRIM(tone)))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
