package com.invitemagic.storage;

import com.invitemagic.invitation.generation.GenerationProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component("invitationStorage")
@Profile("storage-production")
class StorageReadiness implements HealthIndicator {
    private final Path managed;
    private final Path legacy;
    private final long minFreeBytes;

    StorageReadiness(LocalAssetStore store, AssetStorageProperties properties, GenerationProperties generation) {
        managed = store.root();
        legacy = Path.of(properties.legacyRoot()).normalize();
        minFreeBytes = generation.minFreeBytes();
    }

    @Override
    public Health health() {
        Path objects = managed.resolve("invitations");
        try {
            LocalAssetStore.rejectLinks(objects);
            LocalAssetStore.rejectLinks(legacy);
            if (Files.isWritable(managed) && Files.isDirectory(objects) && Files.isReadable(objects) && Files.isWritable(objects)
                    && Files.isExecutable(objects) && Files.isDirectory(legacy) && Files.isReadable(legacy)
                    && Files.isExecutable(legacy) && Files.getFileStore(managed).getUsableSpace() >= minFreeBytes) {
                return Health.up().build();
            }
        } catch (IOException | SecurityException ignored) {
            // The private probe reports only status.
        }
        return Health.down().build();
    }
}
