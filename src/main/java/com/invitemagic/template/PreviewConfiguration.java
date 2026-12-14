package com.invitemagic.template;

import com.invitemagic.auth.ClientAddress;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableConfigurationProperties(PreviewProperties.class)
public class PreviewConfiguration implements WebMvcConfigurer {
    private final PreviewRateLimiter limiter;
    public PreviewConfiguration(PreviewProperties limits, ClientAddress addresses) {
        limiter = new PreviewRateLimiter(limits, addresses);
    }
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(limiter).addPathPatterns("/api/v1/templates/*/preview");
    }
}
