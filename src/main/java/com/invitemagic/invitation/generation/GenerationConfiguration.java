package com.invitemagic.invitation.generation;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import java.time.Clock;

@Configuration
@EnableConfigurationProperties(GenerationProperties.class)
public class GenerationConfiguration {
    @Bean("generationClock") Clock generationClock() { return Clock.systemUTC(); }
}
