package com.invitemagic.template;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableConfigurationProperties(PreviewProperties.class)
public class PreviewConfiguration implements WebMvcConfigurer {
    private final PreviewRateLimiter limiter;
    public PreviewConfiguration(PreviewProperties limits) { limiter = new PreviewRateLimiter(limits); }
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(limiter).addPathPatterns("/api/v1/templates/*/preview");
    }
}
