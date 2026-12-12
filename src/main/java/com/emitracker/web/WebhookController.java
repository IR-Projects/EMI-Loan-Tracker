package com.emitracker.web;

import com.emitracker.application.DueDateScanner;
import com.emitracker.application.LoanNotFoundException;
import com.emitracker.domain.payment.IdempotencyConflictException;
import com.emitracker.domain.payment.PaymentResult;
import com.emitracker.domain.payment.webhook.WebhookHandler;
import com.emitracker.domain.payment.webhook.WebhookPayload;
import com.emitracker.domain.payment.webhook.WebhookRejectedException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;

/** Where the payment provider calls us. Every rule lives in {@link WebhookHandler}. */
@RestController
public class WebhookController {

    private final WebhookHandler handler;
    private final DueDateScanner scanner;
    private final Clock clock;

    public WebhookController(WebhookHandler handler, DueDateScanner scanner, Clock clock) {
        this.handler = handler;
        this.scanner = scanner;
        this.clock = clock;
    }

    @PostMapping("/api/webhooks/payments")
    ResponseEntity<String> receive(@RequestBody WebhookPayload payload) {
        PaymentResult result = handler.handle(payload);
        if (!result.isDuplicate()) {
            scanner.scan(LocalDate.now(clock)); // bring the loan's stored status up to date
        }
        return ResponseEntity.ok(result.status().name());
    }

    @ExceptionHandler(WebhookRejectedException.class)
    ResponseEntity<String> rejected(WebhookRejectedException e) {
        return ResponseEntity.badRequest().body(e.getMessage());
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ResponseEntity<String> conflict(IdempotencyConflictException e) {
        return ResponseEntity.status(409).body(e.getMessage());
    }

    @ExceptionHandler(LoanNotFoundException.class)
    ResponseEntity<String> unknownLoan(LoanNotFoundException e) {
        return ResponseEntity.status(404).body(e.getMessage());
    }
}
