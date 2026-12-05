package com.invitemagic.cinematic;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import static com.invitemagic.cinematic.VideoDtos.*;

@Repository
class VideoLeases {
    private static final String ACTIVE="""
            WHERE id=? AND lease_owner=? AND fence=? AND status='RUNNING' AND lease_until>UTC_TIMESTAMP(6)
            """;
    private static final String CLEAR="lease_owner=NULL,lease_until=NULL,attempt_key=NULL,";
    private final JdbcTemplate jdbc;
    private final VideoProperties limits;
    private final MeterRegistry metrics;

    VideoLeases(JdbcTemplate jdbc,VideoProperties limits,MeterRegistry metrics) {
        this.jdbc=jdbc;this.limits=limits;this.metrics=metrics;
    }

    record Claim(String id,String snapshot,String owner,long fence,int attempt,String key) {}
    record Payload(String json,String digest) {}
    private record Candidate(String id,String snapshot,long fence,int attempts,boolean cancel) {}

    @Transactional(isolation=Isolation.READ_COMMITTED)
    Optional<Claim> claim(String worker) {
        recover();
        var due=jdbc.query("""
                SELECT id,snapshot_id,fence,attempts,cancel_requested FROM cinematic_render_jobs
                WHERE status='QUEUED' AND next_attempt_at<=UTC_TIMESTAMP(6)
                ORDER BY next_attempt_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
                """,VideoLeases::candidate);
        if(due.isEmpty()) return Optional.empty();
        var row=due.getFirst();
        var claim=new Claim(row.id(),row.snapshot(),worker,row.fence()+1,row.attempts()+1,UUID.randomUUID().toString());
        jdbc.update("""
                UPDATE cinematic_render_jobs SET status='RUNNING',phase='PREFLIGHT',progress=0,attempts=?,fence=?,
                lease_owner=?,attempt_key=?,lease_until=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)),failure_code=NULL,
                failure_scene=NULL,retryable=FALSE,started_at=COALESCE(started_at,UTC_TIMESTAMP(6)),
                updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=? AND status='QUEUED'
                """,claim.attempt(),claim.fence(),worker,claim.key(),limits.leaseSeconds(),row.id());
        return Optional.of(claim);
    }

    private void recover() {
        var expired=jdbc.query("""
                SELECT id,snapshot_id,fence,attempts,cancel_requested FROM cinematic_render_jobs
                WHERE status='RUNNING' AND lease_until<=UTC_TIMESTAMP(6)
                ORDER BY lease_until,id LIMIT 12 FOR UPDATE SKIP LOCKED
                """,VideoLeases::candidate);
        for(var row : expired) {
            boolean retry=!row.cancel() && row.attempts()<limits.maxAttempts();
            var status=row.cancel() ? Status.CANCELLED : retry ? Status.QUEUED : Status.FAILED;
            int rows=jdbc.update("""
                    UPDATE cinematic_render_jobs SET status=?,phase=?,failure_code=?,failure_scene=NULL,retryable=?,
                    """+CLEAR+"""
                    next_attempt_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)),
                    finished_at=CASE WHEN ?='QUEUED' THEN NULL ELSE UTC_TIMESTAMP(6) END,
                    updated_at=UTC_TIMESTAMP(6),version=version+1
                    WHERE id=? AND fence=? AND status='RUNNING' AND lease_until<=UTC_TIMESTAMP(6)
                    """,status.name(),retry?Phase.WAITING.name():Phase.DONE.name(),
                    row.cancel()?null:Failure.ATTEMPT_EXPIRED.name(),retry,delay(row.attempts()),status.name(),row.id(),row.fence());
            if(rows>0) metrics.counter("invitemagic.video.lease.recovered","status",status.name()).increment();
        }
    }

    Payload snapshot(Claim claim) {
        return jdbc.queryForObject("SELECT payload,payload_digest FROM cinematic_render_snapshots WHERE id=?",
                (rs,n)->new Payload(rs.getString(1),rs.getString(2)),claim.snapshot());
    }

    boolean heartbeat(Claim claim) {
        return jdbc.update("""
                UPDATE cinematic_render_jobs SET lease_until=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6))
                """+ACTIVE+" AND cancel_requested=FALSE",limits.leaseSeconds(),claim.id(),claim.owner(),claim.fence())==1;
    }

    boolean progress(Claim claim,Phase phase,int progress) {
        return jdbc.update("""
                UPDATE cinematic_render_jobs SET phase=?,progress=GREATEST(progress,?),updated_at=UTC_TIMESTAMP(6),version=version+1
                """+ACTIVE+" AND cancel_requested=FALSE",phase.name(),progress,claim.id(),claim.owner(),claim.fence())==1;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    boolean complete(Claim claim,Metadata asset) {
        int updated=jdbc.update("""
                UPDATE cinematic_render_jobs SET status='COMPLETED',phase='DONE',progress=100,
                """+CLEAR+"""
                updated_at=UTC_TIMESTAMP(6),finished_at=UTC_TIMESTAMP(6),version=version+1
                """+ACTIVE+" AND cancel_requested=FALSE",claim.id(),claim.owner(),claim.fence());
        if(updated!=1) return false;
        jdbc.update("""
                INSERT INTO cinematic_video_assets
                (job_id,storage_key,byte_count,sha256,duration_ms,frame_count,width,height,fps,video_codec,audio_codec,created_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(6))
                """,claim.id(),claim.key(),asset.byteCount(),asset.sha256(),asset.durationMs(),asset.frameCount(),
                asset.width(),asset.height(),asset.fps(),asset.videoCodec(),asset.audioCodec());
        return true;
    }

    boolean fail(Claim claim,VideoFailure failure) {
        boolean retry=failure.transientFailure && claim.attempt()<limits.maxAttempts();
        return jdbc.update("""
                UPDATE cinematic_render_jobs SET status=CASE WHEN cancel_requested THEN 'CANCELLED' ELSE ? END,
                phase=CASE WHEN cancel_requested THEN 'DONE' ELSE ? END,
                failure_code=CASE WHEN cancel_requested THEN NULL ELSE ? END,
                failure_scene=CASE WHEN cancel_requested THEN NULL ELSE ? END,
                retryable=(NOT cancel_requested AND ?),
                """+CLEAR+"""
                next_attempt_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)),
                finished_at=CASE WHEN cancel_requested OR NOT ? THEN UTC_TIMESTAMP(6) ELSE NULL END,
                updated_at=UTC_TIMESTAMP(6),version=version+1
                """+ACTIVE,retry?Status.QUEUED.name():Status.FAILED.name(),
                retry?Phase.WAITING.name():Phase.DONE.name(),failure.code.name(),failure.scene,retry,delay(claim.attempt()),
                retry,claim.id(),claim.owner(),claim.fence())==1;
    }

    enum Cleanup { KEEP, WORK_ONLY, WORK_AND_FILE }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    Cleanup cleanupState(String key) {
        // Wait for an in-flight publication before reading its committed asset reference.
        var live=jdbc.query("""
                SELECT lease_until>UTC_TIMESTAMP(6) FROM cinematic_render_jobs WHERE attempt_key=? FOR UPDATE
                """,(rs,n)->rs.getBoolean(1),key);
        if(live.stream().anyMatch(Boolean.TRUE::equals)) return Cleanup.KEEP;
        boolean saved=Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM cinematic_video_assets WHERE storage_key=?)",Boolean.class,key));
        return saved ? Cleanup.WORK_ONLY : Cleanup.WORK_AND_FILE;
    }

    private static Candidate candidate(java.sql.ResultSet rs,int row) throws java.sql.SQLException {
        return new Candidate(rs.getString("id"),rs.getString("snapshot_id"),rs.getLong("fence"),
                rs.getInt("attempts"),rs.getBoolean("cancel_requested"));
    }

    private static int delay(int attempt) {
        return (5 << Math.min(4,Math.max(0,attempt-1))) + ThreadLocalRandom.current().nextInt(4);
    }
}
