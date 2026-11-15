package com.invitemagic.invitation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.nio.file.*;
import java.io.IOException;

@Component
public class StoredInvitationFiles {
    private final Path storage;
    public StoredInvitationFiles(@Value("${app.storage.location}") String location) { storage = Path.of(location); }
    public Path resolve(String stored) {
        try {
            if (stored == null || stored.isBlank()) throw new IOException();
            Path path = Path.of(stored).toRealPath();
            if (!path.startsWith(storage.toRealPath()) || !Files.isRegularFile(path) || Files.size(path) == 0) throw new IOException();
            return path;
        } catch (IOException | InvalidPathException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "File is not available");
        }
    }
}
