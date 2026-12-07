package com.emitracker.domain.notification;

import com.emitracker.domain.Money;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.event.LateFeeAccrued;
import com.emitracker.domain.event.LoanStateChanged;
import com.emitracker.domain.event.PaymentRecorded;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class NotificationDispatcherTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private final UUID loanId = UUID.randomUUID();
    private final InMemoryEventBus bus = new InMemoryEventBus();
    private final InMemoryNotificationSender sender = new InMemoryNotificationSender();

    NotificationDispatcherTest() {
        new NotificationDispatcher(sender).register(bus);
    }

    private static Money tl(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    private LoanStateChanged changedTo(String to) {
        return new LoanStateChanged(loanId, "X", "Active", to, LocalDate.of(2026, 3, 1));
    }

    @Test
    void payment_producesAReceipt() {
        bus.publish(new PaymentRecorded(loanId, "p1", tl(1_800), tl(500), tl(1_000), tl(300), tl(0),
                LocalDateTime.of(2026, 3, 1, 12, 0)));

        assertEquals(1, sender.getSent().size());
        Notification n = sender.getSent().get(0);
        assertEquals(loanId, n.loanId());
        assertEquals("Payment received", n.subject());
        assertTrue(n.body().contains("We received your payment"));
    }

    @Test
    void overpayment_isMentioned() {
        bus.publish(new PaymentRecorded(loanId, "p1", tl(11_000), tl(500), tl(1_000), tl(9_000), tl(500),
                LocalDateTime.of(2026, 3, 1, 12, 0)));

        assertTrue(sender.getSent().get(0).body().contains("more than you owed"));
    }

    @Test
    void lateFee_producesANotice() {
        bus.publish(new LateFeeAccrued(loanId, tl(100), LocalDate.of(2026, 3, 1)));

        assertEquals("Late fee added", sender.getSent().get(0).subject());
    }

    @Test
    void importantStateChanges_areAnnounced() {
        for (String state : new String[] {"Due", "Overdue", "Delinquent", "Closed", "Active"}) {
            bus.publish(changedTo(state));
        }

        assertEquals(5, sender.getSent().size());
        assertEquals("Loan status: Overdue", sender.getSent().get(1).subject());
    }

    @Test
    void unknownStates_areNotAnnounced() {
        bus.publish(changedTo("SomethingNew"));

        assertTrue(sender.getSent().isEmpty());
    }

    @Test
    void aBrokenSender_doesNotBreakThePublisher() {
        InMemoryEventBus localBus = new InMemoryEventBus();
        new NotificationDispatcher(n -> { throw new IllegalStateException("SMS provider down"); }).register(localBus);

        localBus.publish(new LateFeeAccrued(loanId, tl(100), LocalDate.of(2026, 3, 1))); // must not throw

        assertEquals(1, localBus.getDeliveryFailures().size());
    }
}
