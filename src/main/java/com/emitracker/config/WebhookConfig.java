package com.emitracker.config;

import com.emitracker.domain.payment.DuesProvider;
import com.emitracker.domain.payment.PaymentService;
import com.emitracker.domain.payment.webhook.WebhookHandler;
import com.emitracker.domain.payment.webhook.WebhookSignatureVerifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;

/** Builds the webhook handler from the beans in {@link ApplicationConfig}. */
@Configuration
public class WebhookConfig {

    @Bean
    WebhookHandler webhookHandler(@Value("${emitracker.webhook.secret}") String secret,
                                  PaymentService payments, DuesProvider dues, Clock clock) {
        return new WebhookHandler(
                new WebhookSignatureVerifier(secret.getBytes(StandardCharsets.UTF_8)),
                payments, dues, clock, Duration.ofMinutes(5));
    }
}
