package com.invitemagic.invitation.generation;

import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.generation")
public record GenerationProperties(
        @DefaultValue("false") boolean requireKey,
        @DefaultValue("300") @Min(30) @Max(3600) int leaseSeconds,
        @DefaultValue("3") @Min(1) @Max(10) int maxAttempts,
        @DefaultValue("5") @Min(0) @Max(300) int retryBackoffSeconds,
        @DefaultValue("2") @Min(1) @Max(8) int maxConcurrentRenders,
        @DefaultValue("20971520") @Min(1024) @Max(104857600) long maxFileBytes,
        @DefaultValue("10000000") @Min(1) @Max(25000000) long maxPixels,
        @DefaultValue("67108864") @Min(0) long minFreeBytes,
        @DefaultValue("86400") @Min(3600) long reconciliationGraceSeconds) {}
