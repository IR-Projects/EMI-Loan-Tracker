package com.emitracker.domain.notification;

import com.emitracker.domain.event.EventBus;
import com.emitracker.domain.event.LateFeeAccrued;
import com.emitracker.domain.event.LoanStateChanged;
import com.emitracker.domain.event.PaymentRecorded;

import java.util.Objects;

/**
 * Listens to domain events and tells the borrower what happened.
 *
 * <p>Event-driven on purpose: the payment and fee code never calls a notifier. Adding a new
 * kind of message means subscribing to one more event here, and the code that produces the event
 * stays untouched. If a sender fails, the event bus isolates it, so the payment that triggered
 * the message is not affected.
 */
public final class NotificationDispatcher {

    private final NotificationSender sender;

    public NotificationDispatcher(NotificationSender sender) {
        this.sender = Objects.requireNonNull(sender, "sender must not be null");
    }

    /** Subscribes this dispatcher to the events it turns into messages. */
    public void register(EventBus bus) {
        Objects.requireNonNull(bus, "bus must not be null");
        bus.subscribe(PaymentRecorded.class, this::onPayment);
        bus.subscribe(LateFeeAccrued.class, this::onLateFee);
        bus.subscribe(LoanStateChanged.class, this::onStateChange);
    }

    private void onPayment(PaymentRecorded e) {
        StringBuilder body = new StringBuilder("We received your payment of " + e.amount() + ".");
        body.append(" Applied to fees: ").append(e.feesPaid())
                .append(", interest: ").append(e.interestPaid())
                .append(", principal: ").append(e.principalPaid()).append('.');
        if (e.excess().isPositive()) {
            body.append(" ").append(e.excess()).append(" was more than you owed.");
        }
        sender.send(new Notification(e.loanId(), "Payment received", body.toString()));
    }

    private void onLateFee(LateFeeAccrued e) {
        sender.send(new Notification(e.loanId(), "Late fee added",
                "A late fee of " + e.amount() + " was added to your loan for " + e.forDate() + "."));
    }

    private void onStateChange(LoanStateChanged e) {
        String body = switch (e.to()) {
            case "Due" -> "A payment on your loan is now due.";
            case "Overdue" -> "Your payment is overdue. Late fees may apply.";
            case "Delinquent" -> "Your loan is seriously past due. Please contact your lender.";
            case "Closed" -> "Your loan is fully paid. Thank you.";
            case "Active" -> "Your loan is up to date.";
            default -> null;
        };
        if (body != null) {
            sender.send(new Notification(e.loanId(), "Loan status: " + e.to(), body));
        }
    }
}
