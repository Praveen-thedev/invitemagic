package com.invitemagic.microsite;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.microsite.MicrositeModels.*;

@Repository
class MicrositeStore {
    private final JdbcTemplate db;
    private final JsonMapper json;

    MicrositeStore(JdbcTemplate db, JsonMapper json) { this.db = db; this.json = json; }

    Optional<Site> site(long invitation) {
        return db.query("""
                SELECT s.*, EXISTS(SELECT 1 FROM wedding_microsite_publications p WHERE p.invitation_id=s.invitation_id) AS slug_locked
                FROM wedding_microsites s WHERE s.invitation_id=?
                """, (r, n) -> new Site(invitation, r.getString("slug"), r.getLong("version"),
                json.readValue(r.getString("draft_json"), Draft.class), r.getBoolean("slug_locked"),
                r.getString("active_publication")), invitation).stream().findFirst();
    }

    void save(long invitation, long version, Draft draft) {
        String data = encode(draft);
        if (version == 0) {
            db.update("""
                INSERT INTO wedding_microsites (invitation_id,slug,draft_json,version,created_at,updated_at)
                VALUES (?,?,?,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, invitation, draft.slug(), data);
        } else if (db.update("""
                UPDATE wedding_microsites SET slug=?, draft_json=?, version=version+1, updated_at=UTC_TIMESTAMP(6)
                WHERE invitation_id=? AND version=?
                """, draft.slug(), data, invitation, version) != 1) throw stale();
    }

    String encode(Object value) { return json.writeValueAsString(value); }

    Optional<Publication> retry(long invitation, String key) {
        return db.query("SELECT * FROM wedding_microsite_publications WHERE invitation_id=? AND idempotency_key=?",
                (r, n) -> publication(r), invitation, key).stream().findFirst();
    }

    Optional<Publication> active(String slug) {
        return db.query("""
                SELECT p.* FROM wedding_microsites s JOIN wedding_microsite_publications p ON p.id=s.active_publication
                WHERE s.slug=?
                """, (r, n) -> publication(r), slug).stream().findFirst();
    }

    boolean isActive(String slug) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM wedding_microsites WHERE slug=? AND active_publication IS NOT NULL)
                """, Boolean.class, slug));
    }

    Publication insert(Publication row, String key) {
        db.update("""
                INSERT INTO wedding_microsite_publications (id,invitation_id,site_version,idempotency_key,request_digest,
                    public_json,card_version,video_job_id,video_digest,published_at)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """, row.id(), row.invitationId(), row.version(), key, row.requestDigest(), encode(row.content()),
                row.cardVersion(), row.videoJob(), row.videoDigest(), LocalDateTime.ofInstant(row.publishedAt(), ZoneOffset.UTC));
        return row;
    }

    void point(long invitation, long version, String publication) {
        if (db.update("""
                UPDATE wedding_microsites SET active_publication=?, version=version+1, updated_at=UTC_TIMESTAMP(6)
                WHERE invitation_id=? AND version=?
                """, publication, invitation, version) != 1) throw stale();
    }

    private Publication publication(ResultSet r) throws SQLException {
        return new Publication(r.getString("id"), r.getLong("invitation_id"), r.getLong("site_version"),
                r.getString("request_digest"), json.readValue(r.getString("public_json"), Content.class),
                r.getString("card_version"), r.getString("video_job_id"), r.getString("video_digest"),
                r.getObject("published_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));
    }
}
