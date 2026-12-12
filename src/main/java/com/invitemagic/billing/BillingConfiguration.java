package com.invitemagic.billing;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(BillingSettings.class)
class BillingConfiguration {
    @Bean(defaultCandidate=false)
    org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler billingScheduler() {
        var scheduler=new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("billing-recovery-");
        return scheduler;
    }

    @Bean
    @ConditionalOnProperty(prefix="app.billing",name="mode",havingValue="TEST")
    PaymentGateway razorpay(BillingSettings settings,JsonMapper json) {
        return new RazorpayGateway(settings,json);
    }
}

