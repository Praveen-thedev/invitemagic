package com.invitemagic.cinematic;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("videoRenderer")
final class VideoHealth implements HealthIndicator {
    private final VideoProperties properties;
    private final VideoTools tools;

    VideoHealth(VideoProperties properties,VideoTools tools) { this.properties=properties;this.tools=tools; }

    @Override public Health health() {
        if(!properties.enabled()) return Health.up().withDetail("enabled",false).build();
        return (tools.available()?Health.up():Health.down()).withDetail("enabled",true).build();
    }
}
