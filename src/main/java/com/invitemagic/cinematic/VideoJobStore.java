package com.invitemagic.cinematic;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import static com.invitemagic.cinematic.VideoDtos.*;

@Repository
class VideoJobStore {
    private static final String VIEW="""
            SELECT j.*, a.storage_key,a.byte_count,a.sha256,a.duration_ms,a.frame_count,a.width,a.height,a.fps,
                   a.video_codec,a.audio_codec
            FROM cinematic_render_jobs j LEFT JOIN cinematic_video_assets a ON a.job_id=j.id
            """;
    private static final String SCOPE=" WHERE j.invitation_id=? AND j.owner_customer_id=?";
    final JdbcTemplate jdbc;

    VideoJobStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    void lockAdmission() {
        jdbc.queryForObject("SELECT id FROM cinematic_video_admission WHERE id=1 FOR UPDATE",Integer.class);
    }

    record Existing(String id,String hash) {}
    record StoredVideo(String key,Metadata metadata) {}
    record View(Job job,StoredVideo stored) {}

    Optional<Existing> existing(long invitation,long customer,String key) {
        return jdbc.query("""
                SELECT id,request_hash FROM cinematic_render_jobs
                WHERE invitation_id=? AND owner_customer_id=? AND idempotency_key=?
                """,(rs,n)->new Existing(rs.getString("id"),rs.getString("request_hash")),invitation,customer,key)
                .stream().findFirst();
    }

    int active() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM cinematic_render_jobs WHERE status IN ('QUEUED','RUNNING')",Integer.class);
    }

    int queued() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM cinematic_render_jobs WHERE status='QUEUED'",Integer.class);
    }

    long oldestQueuedSeconds() {
        return jdbc.queryForObject("""
                SELECT COALESCE(TIMESTAMPDIFF(SECOND,MIN(created_at),UTC_TIMESTAMP(6)),0)
                FROM cinematic_render_jobs WHERE status='QUEUED'
                """,Long.class);
    }

    int activeFor(long customer) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM cinematic_render_jobs WHERE owner_customer_id=? AND status IN ('QUEUED','RUNNING')
                """,Integer.class,customer);
    }

    void insert(long invitation,long customer,String key,String hash,String id,String snapshotId,VideoSnapshot snapshot,
            VideoSnapshotCodec.Encoded encoded) {
        jdbc.update("""
                INSERT INTO cinematic_render_snapshots
                (id,invitation_id,schema_version,template_code,template_version,template_digest,engine_revision,payload,payload_digest,created_at)
                VALUES (?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(6))
                """,snapshotId,invitation,snapshot.schemaVersion(),snapshot.templateCode(),snapshot.templateVersion(),
                snapshot.templateDigest(),snapshot.engineRevision(),encoded.payload(),encoded.digest());
        jdbc.update("""
                INSERT INTO cinematic_render_jobs
                (id,invitation_id,owner_customer_id,snapshot_id,idempotency_key,request_hash,status,phase,next_attempt_at,created_at,updated_at)
                VALUES (?,?,?,?,?,?,'QUEUED','WAITING',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """,id,invitation,customer,snapshotId,key,hash);
    }

    Optional<View> find(long invitation,long customer,String id) {
        return jdbc.query(VIEW+SCOPE+" AND j.id=?",VideoJobStore::row,invitation,customer,id).stream().findFirst();
    }

    List<View> history(long invitation,long customer,int page,int size) {
        return jdbc.query(VIEW+SCOPE+" ORDER BY j.created_at DESC,j.id DESC LIMIT ? OFFSET ?",
                VideoJobStore::row,invitation,customer,size+1,(long)page*size);
    }

    Optional<Status> lockJob(long invitation,long customer,String id) {
        return jdbc.query("""
                SELECT status FROM cinematic_render_jobs WHERE invitation_id=? AND owner_customer_id=? AND id=? FOR UPDATE
                """,(rs,n)->Status.valueOf(rs.getString(1)),invitation,customer,id).stream().findFirst();
    }

    void cancel(String id,Status status) {
        if(status==Status.QUEUED) {
            jdbc.update("""
                    UPDATE cinematic_render_jobs SET status='CANCELLED',phase='DONE',cancel_requested=TRUE,
                    failure_code=NULL,failure_scene=NULL,retryable=FALSE,finished_at=UTC_TIMESTAMP(6),
                    updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=? AND status='QUEUED'
                    """,id);
        } else if(status==Status.RUNNING) {
            jdbc.update("""
                    UPDATE cinematic_render_jobs SET cancel_requested=TRUE,updated_at=UTC_TIMESTAMP(6),version=version+1
                    WHERE id=? AND status='RUNNING' AND cancel_requested=FALSE
                    """,id);
        }
    }

    private static View row(ResultSet rs,int row) throws SQLException {
        var key=rs.getString("storage_key");
        Metadata video=key==null ? null : new Metadata(rs.getLong("byte_count"),rs.getString("sha256"),
                rs.getInt("duration_ms"),rs.getInt("frame_count"),rs.getInt("width"),rs.getInt("height"),rs.getInt("fps"),
                rs.getString("video_codec"),rs.getString("audio_codec"));
        var failure=rs.getString("failure_code");
        var job=new Job(rs.getString("id"),Status.valueOf(rs.getString("status")),Phase.valueOf(rs.getString("phase")),
                rs.getInt("progress"),rs.getInt("attempts"),rs.getBoolean("cancel_requested"),
                failure==null ? null : Failure.valueOf(failure),rs.getString("failure_scene"),rs.getBoolean("retryable"),
                timestamp(rs,"created_at"),timestamp(rs,"updated_at"),timestamp(rs,"started_at"),timestamp(rs,"finished_at"),video);
        return new View(job,key==null ? null : new StoredVideo(key,video));
    }

    private static Instant timestamp(ResultSet rs,String name) throws SQLException {
        var value=rs.getObject(name,LocalDateTime.class);
        return value==null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
