-- Apply once after V008. Existing rows retain NULL without guessed deduplication/backfill.
ALTER TABLE invitation_rsvps ADD COLUMN submission_key_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL;
CREATE UNIQUE INDEX uk_rsvp_submission ON invitation_rsvps (invitation_id, submission_key_hash);
