package com.invitemagic.cinematic;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.video")
record VideoProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String ffmpeg,
        @DefaultValue("") String ffprobe,
        @DefaultValue("180") @Min(20) @Max(180) int maxSeconds,
        @DefaultValue("104857600") @Min(1048576) @Max(104857600) long maxBytes,
        @DefaultValue("1073741824") @Min(134217728) @Max(1073741824) long workBytes,
        @DefaultValue("2") @Min(1) @Max(10) int ownerLimit,
        @DefaultValue("20") @Min(1) @Max(100) int queueLimit,
        @DefaultValue("2") @Min(1) @Max(4) int threads,
        @DefaultValue("900") @Min(30) @Max(900) int attemptSeconds,
        @DefaultValue("3") @Min(1) @Max(3) int maxAttempts,
        @DefaultValue("60") @Min(5) @Max(120) int leaseSeconds,
        @DefaultValue("15") @Min(1) @Max(30) int heartbeatSeconds) {

    VideoProperties {
        if ((long) heartbeatSeconds * 2 >= leaseSeconds) {
            throw new IllegalArgumentException("Video heartbeat must be less than half the lease");
        }
    }
}
