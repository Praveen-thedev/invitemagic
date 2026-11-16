package com.invitemagic.storage;

import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.assets")
public record AssetStorageProperties(
        @DefaultValue("local") String adapter,
        @NotBlank String root,
        @NotBlank String legacyRoot,
        String legacyOriginalRoot,
        @DefaultValue("false") boolean requireAbsoluteRoot,
        @DefaultValue("false") boolean requireExistingRoot,
        @DefaultValue("20971520") @Min(1024) @Max(104857600) long maxFileBytes,
        @DefaultValue("10000000") @Min(1) @Max(25000000) long maxPixels,
        @DefaultValue("0") @Min(0) long customerQuotaBytes,
        @DefaultValue("2592000") @Min(0) long retentionSeconds,
        @DefaultValue("100") @Min(1) @Max(500) int batchSize,
        @DefaultValue("5000") @Min(1) @Max(30000) long scanMillis,
        @DefaultValue("5") @Min(1) @Max(20) int maxDeletesPerRun,
        @DefaultValue("false") boolean cleanupEnabled,
        @DefaultValue("false") boolean migrationEnabled) {}
