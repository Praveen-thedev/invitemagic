package com.invitemagic.cinematic;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;

final class VideoDtos {
    private VideoDtos() {}

    enum Status { QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED }
    enum Phase { WAITING, PREFLIGHT, RENDERING, ENCODING, VERIFYING, PUBLISHING, DONE }
    enum Failure {
        TEMPLATE_VERSION_UNAVAILABLE, TEXT_OVERFLOW, SNAPSHOT_INVALID, RESOURCE_LIMIT,
        RENDERER_UNAVAILABLE, ENCODER_FAILED, INVALID_VIDEO, STORAGE_FAILED, ATTEMPT_EXPIRED
    }

    record Submit(@NotNull @Valid StoryboardDtos.Options options,
            @NotNull @Pattern(regexp="[a-f0-9]{64}") String snapshotFingerprint,
            @Pattern(regexp="[A-Z][A-Z0-9_]{2,39}") String musicCode) {}
    record Music(String code, String name, String license) {}
    record Metadata(long byteCount, String sha256, int durationMs, int frameCount,
            int width, int height, int fps, String videoCodec, String audioCodec) {}
    record Job(String id, Status status, Phase phase, int progress, int attempts,
            boolean cancelRequested, Failure failureCode, String failureScene, boolean retryable,
            Instant createdAt, Instant updatedAt, Instant startedAt, Instant finishedAt, Metadata video) {}
    record History(boolean rendererAvailable, List<Job> jobs, boolean hasMore) {
        History { jobs = List.copyOf(jobs); }
    }
}
