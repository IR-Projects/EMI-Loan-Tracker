package com.emitracker.domain.event;

import com.emitracker.domain.Money;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class InMemoryEventBusTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private final UUID loanId = UUID.randomUUID();

    private LateFeeAccrued fee() {
        return new LateFeeAccrued(loanId, Money.ofMinor(100, TRY), LocalDate.of(2026, 3, 1));
    }

    private LoanStateChanged change() {
        return new LoanStateChanged(loanId, "GRACE_EXPIRED", "Due", "Overdue", LocalDate.of(2026, 3, 1));
    }

    @Test
    void subscriberReceivesOnlyItsOwnEventType() {
        InMemoryEventBus bus = new InMemoryEventBus();
        List<LateFeeAccrued> received = new ArrayList<>();
        bus.subscribe(LateFeeAccrued.class, received::add);

        LateFeeAccrued fee = fee();
        bus.publish(fee);
        bus.publish(change());

        assertEquals(1, received.size());
        assertSame(fee, received.get(0));
    }

    @Test
    void subscribeAll_receivesEveryEvent() {
        InMemoryEventBus bus = new InMemoryEventBus();
        List<DomainEvent> received = new ArrayList<>();
        bus.subscribeAll(received::add);

        bus.publish(fee());
        bus.publish(change());

        assertEquals(2, received.size());
    }

    @Test
    void failingSubscriber_doesNotStopOthers_andIsRecorded() {
        InMemoryEventBus bus = new InMemoryEventBus();
        List<DomainEvent> received = new ArrayList<>();
        bus.subscribeAll(e -> { throw new IllegalStateException("sender is down"); });
        bus.subscribeAll(received::add);

        LateFeeAccrued fee = fee();
        bus.publish(fee); // must not throw

        assertEquals(1, received.size());
        assertEquals(1, bus.getDeliveryFailures().size());
        assertSame(fee, bus.getDeliveryFailures().get(0).event());
        assertTrue(bus.getDeliveryFailures().get(0).cause() instanceof IllegalStateException);
    }

    @Test
    void eventTypeIsTheClassName() {
        assertEquals("LateFeeAccrued", fee().type());
        assertEquals("LoanStateChanged", change().type());
    }

    @Test
    void publishingWithNoSubscribers_isHarmless() {
        new InMemoryEventBus().publish(fee());
        EventPublisher.none().publish(fee());
    }
}
