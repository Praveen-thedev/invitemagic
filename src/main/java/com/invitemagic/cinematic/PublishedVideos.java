package com.invitemagic.cinematic;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Resolves completed immutable jobs for publication callers that already authorized the invitation. */
@Component
public class PublishedVideos {
    private final VideoJobStore jobs;
    private final VideoContent content;

    PublishedVideos(VideoJobStore jobs, VideoContent content) { this.jobs = jobs; this.content = content; }

    public Optional<String> digest(long invitation, long owner, String job) {
        return completed(invitation, owner, job).map(asset -> asset.metadata().sha256());
    }

    public void serve(long invitation, long owner, String job, String digest,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        content.serve(pinned(invitation, owner, job, digest), request, response, false);
    }

    public void verify(long invitation, long owner, String job, String digest) throws IOException {
        content.verify(pinned(invitation, owner, job, digest));
    }

    private VideoJobStore.StoredVideo pinned(long invitation, long owner, String job, String digest) {
        return completed(invitation, owner, job).filter(row -> row.metadata().sha256().equals(digest))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Optional<VideoJobStore.StoredVideo> completed(long invitation, long owner, String job) {
        if (!VideoAdmission.uuid(job)) return Optional.empty();
        return jobs.find(invitation, owner, job).filter(view -> view.job().status() == VideoDtos.Status.COMPLETED)
                .map(VideoJobStore.View::stored);
    }
}
