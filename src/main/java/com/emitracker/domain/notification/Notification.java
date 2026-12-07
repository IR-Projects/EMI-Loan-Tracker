package com.emitracker.domain.notification;

import java.util.Objects;
import java.util.UUID;

/** A message for the borrower of a loan. How it is delivered (email, SMS, push) is not its concern. */
public record Notification(UUID loanId, String subject, String body) {

    public Notification {
        Objects.requireNonNull(loanId, "loanId must not be null");
        Objects.requireNonNull(subject, "subject must not be null");
        Objects.requireNonNull(body, "body must not be null");
    }
}
