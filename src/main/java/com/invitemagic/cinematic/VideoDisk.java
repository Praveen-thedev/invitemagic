package com.invitemagic.cinematic;

import com.invitemagic.storage.LocalAssetStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.stereotype.Component;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

@Component
final class VideoDisk {
    static final String OUTPUT="verified.mp4";
    private final Path root;
    private final VideoProperties limits;
    private final MeterRegistry metrics;

    VideoDisk(LocalAssetStore assets,VideoProperties limits,MeterRegistry metrics) {
        this.root=assets.root();
        this.limits=limits;
        this.metrics=metrics;
    }

    Path createAttempt(String key) throws IOException {
        if(!VideoAdmission.uuid(key)) throw new IOException("Invalid attempt key");
        Path work=directory("video-attempts");
        if(Files.getFileStore(work).getUsableSpace()<Math.min(limits.workBytes(),256L*1024*1024)) {
            throw VideoFailure.retry(VideoDtos.Failure.RESOURCE_LIMIT);
        }
        return guard(Files.createDirectory(work.resolve(key)));
    }

    void checkBudget(Path attempt) {
        try {
            long total=0;
            try(var files=Files.newDirectoryStream(guard(attempt))) {
                for(Path file:files) {
                    if(!Files.isRegularFile(file,NOFOLLOW_LINKS)) throw new IOException("Unexpected video work entry");
                    long bytes=Files.size(file);
                    total=Math.addExact(total,bytes);
                    if(total>limits.workBytes() || (OUTPUT.equals(file.getFileName().toString()) && bytes>limits.maxBytes())) {
                        throw VideoFailure.permanent(VideoDtos.Failure.RESOURCE_LIMIT);
                    }
                }
            }
            if(Files.getFileStore(attempt).getUsableSpace()<32L*1024*1024) throw VideoFailure.retry(VideoDtos.Failure.RESOURCE_LIMIT);
        } catch(IOException e) {
            throw VideoFailure.retry(VideoDtos.Failure.STORAGE_FAILED);
        }
    }

    void publish(String key,Path attempt,VideoDtos.Metadata expected) throws IOException {
        Path from=guard(attempt).resolve(OUTPUT);
        Path to=asset(key);
        if(Files.exists(to,NOFOLLOW_LINKS)) throw new IOException("Immutable video key exists");
        var fileStore=Files.getFileStore(from);
        if(!fileStore.equals(Files.getFileStore(to.getParent()))) throw new IOException("Video publication requires one filesystem");
        try(var channel=FileChannel.open(from,READ,WRITE,NOFOLLOW_LINKS)) {
            if(channel.size()!=expected.byteCount() || !checksum(channel).equals(expected.sha256())) {
                throw new IOException("Video changed after verification");
            }
            channel.force(true);
        }
        try { Files.move(from,to,StandardCopyOption.ATOMIC_MOVE); }
        catch(AtomicMoveNotSupportedException e) { Files.move(from,to); }
        forceDirectory(to.getParent());
    }

    FileChannel open(VideoJobStore.StoredVideo saved) throws IOException {
        Path path=existingAsset(saved.key());
        if(!Files.isRegularFile(path,NOFOLLOW_LINKS)) throw new IOException("Video is unavailable");
        var channel=FileChannel.open(path,READ,NOFOLLOW_LINKS);
        boolean verified=false;
        try {
            var expected=saved.metadata();
            if(channel.size()!=expected.byteCount() || expected.byteCount()>104857600L
                    || !expected.sha256().equals(checksum(channel))) throw new IOException("Video integrity check failed");
            channel.position(0);
            verified=true;
            return channel;
        } finally {
            if(!verified) channel.close();
        }
    }

    void cleanup(String key,boolean removeFinal) throws IOException {
        if(!VideoAdmission.uuid(key)) throw new IOException("Invalid attempt key");
        Path attempt=directory("video-attempts").resolve(key);
        if(!Files.exists(attempt,NOFOLLOW_LINKS)) return;
        guard(attempt);
        // Delete only files directly created inside this attempt. A symbolic link is unlinked, never traversed.
        if(removeFinal) {
            Files.deleteIfExists(asset(key));
            forceDirectory(root.resolve("videos"));
        }
        try(var children=Files.newDirectoryStream(attempt)) {
            for(Path child:children) {
                if(Files.isDirectory(child,NOFOLLOW_LINKS)) throw new IOException("Unexpected nested video work directory");
                Files.deleteIfExists(child);
            }
        }
        Files.deleteIfExists(attempt);
    }

    int reconcile(VideoLeases leases) throws IOException {
        var cutoff=Instant.now().minus(Duration.ofHours(2));
        int removed=0;
        try(var paths=Files.newDirectoryStream(directory("video-attempts"))) {
            for(Path path:paths) {
                if(removed>=12) break;
                String key=path.getFileName().toString();
                if(VideoAdmission.uuid(key) && Files.isDirectory(path,NOFOLLOW_LINKS)
                        && Files.getLastModifiedTime(path,NOFOLLOW_LINKS).toInstant().isBefore(cutoff)) {
                    var action=leases.cleanupState(key);
                    if(action!=VideoLeases.Cleanup.KEEP) {
                        try { cleanup(key,action==VideoLeases.Cleanup.WORK_AND_FILE);removed++; }
                        catch(NoSuchFileException ignored) { /* Another worker finished this cleanup. */ }
                    }
                }
            }
        }
        return removed;
    }

    private Path asset(String key) throws IOException {
        Path base=directory("videos");
        if(!VideoAdmission.uuid(key)) throw new IOException("Invalid video key");
        return base.resolve(key+".mp4");
    }

    private Path existingAsset(String key) throws IOException {
        if(!VideoAdmission.uuid(key)) throw new IOException("Invalid video key");
        return guard(root.resolve("videos")).resolve(key+".mp4");
    }

    private Path directory(String name) throws IOException {
        return guard(Files.createDirectories(root.resolve(name)));
    }

    private Path guard(Path directory) throws IOException {
        Path normalized=directory.toAbsolutePath().normalize();
        if(!normalized.startsWith(root) || Files.isSymbolicLink(normalized) || !normalized.toRealPath().equals(normalized)) {
            throw new IOException("Video storage escaped its private root");
        }
        return normalized;
    }

    static String checksum(FileChannel channel) throws IOException {
        var hash=CinematicTemplateRegistry.sha256();
        var bytes=ByteBuffer.allocate(64*1024);
        channel.position(0);
        while(channel.read(bytes)!=-1) {
            bytes.flip();
            hash.update(bytes);
            bytes.clear();
        }
        return HexFormat.of().formatHex(hash.digest());
    }

    private void forceDirectory(Path parent) {
        try(var channel=FileChannel.open(parent,READ)) { channel.force(true); }
        catch(IOException | UnsupportedOperationException e) {
            metrics.counter("invitemagic.storage.directory.force.unsupported").increment();
        }
    }
}
