package com.invitemagic.template;

import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.preview")
public record PreviewProperties(
        @DefaultValue("3600") @Min(1) @Max(86400) long cacheTtlSeconds,
        @DefaultValue("16777216") @Min(1) @Max(268435456) long cacheMaxBytes,
        @DefaultValue("32") @Min(1) @Max(256) int cacheMaxEntries,
        @DefaultValue("2097152") @Min(1) @Max(16777216) int maxPngBytes,
        @DefaultValue("1048576") @Min(1) @Max(4194304) int maxSvgBytes,
        @DefaultValue("1600") @Min(1) @Max(4096) int maxWidth,
        @DefaultValue("2000") @Min(1) @Max(4096) int maxHeight,
        @DefaultValue("4000000") @Min(1) @Max(16777216) long maxPixels,
        @DefaultValue("2") @Min(1) @Max(8) int maxConcurrentRenders,
        @DefaultValue("16") @Min(1) @Max(64) int maxConcurrentRequests,
        @DefaultValue("1000") @Min(1) @Max(5000) long coalesceWaitMillis,
        @DefaultValue("60") @Min(1) @Max(600) int requestsPerWindow,
        @DefaultValue("60") @Min(1) @Max(3600) long rateWindowSeconds,
        @DefaultValue("10000") @Min(1) @Max(100000) int rateMaxClients) {
    public static PreviewProperties defaults() {
        return new PreviewProperties(3600, 16777216, 32, 2097152, 1048576,
                1600, 2000, 4000000, 2, 16, 1000, 60, 60, 10000);
    }
}
