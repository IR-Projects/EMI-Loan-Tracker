package com.emitracker.domain.payment.webhook;

/** The webhook was refused before anything was recorded (bad signature, too old, malformed). */
public class WebhookRejectedException extends RuntimeException {

    public WebhookRejectedException(String message) {
        super(message);
    }
}
