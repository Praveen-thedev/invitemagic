package com.invitemagic.cinematic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
final class VideoMusic {
    private static final VideoDtos.Music TRACK = new VideoDtos.Music("PALACE_DUSK_V1","Palace Dusk","CC0-1.0");
    private final byte[] wav;
    private final String digest;

    VideoMusic() throws IOException {
        try (var input = new ClassPathResource("cinematic/music/palace-dusk-v1.wav").getInputStream()) {
            wav = input.readNBytes(2*1024*1024+1);
        }
        if (wav.length<44 || wav.length>2*1024*1024) throw new IOException("Invalid bundled music length");
        digest = VideoSnapshotCodec.digest(wav);
    }

    List<VideoDtos.Music> catalog() { return List.of(TRACK); }

    String select(String code) {
        if (code == null) return null;
        if (!TRACK.code().equals(code)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unknown cinematic music track");
        return digest;
    }

    void write(VideoSnapshot source, Path destination) throws IOException {
        if (!TRACK.code().equals(source.musicCode()) || !digest.equals(source.musicDigest())) {
            throw VideoFailure.permanent(VideoDtos.Failure.TEMPLATE_VERSION_UNAVAILABLE);
        }
        Files.write(destination,wav,StandardOpenOption.CREATE_NEW);
    }
}
