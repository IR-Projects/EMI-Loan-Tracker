package com.emitracker.domain.audit;

import com.emitracker.domain.Money;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.event.LateFeeAccrued;
import com.emitracker.domain.event.LoanStateChanged;

import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class AuditLoggerTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private final UUID loanId = UUID.randomUUID();
    private final InMemoryEventBus bus = new InMemoryEventBus();
    private final InMemoryAuditLog log = new InMemoryAuditLog();

    AuditLoggerTest() {
        new AuditLogger(log).register(bus);
    }

    @Test
    void everyEventTypeIsRecorded_inOrder() {
        bus.publish(new LoanStateChanged(loanId, "GRACE_EXPIRED", "Due", "Overdue", LocalDate.of(2026, 3, 1)));
        bus.publish(new LateFeeAccrued(loanId, Money.ofMinor(100, TRY), LocalDate.of(2026, 3, 2)));

        List<AuditRecord> records = log.forLoan(loanId);
        assertEquals(2, records.size());
        assertEquals("LoanStateChanged", records.get(0).eventType());
        assertEquals("LateFeeAccrued", records.get(1).eventType());
        assertEquals(LocalDate.of(2026, 3, 2).atStartOfDay(), records.get(1).at());
    }

    @Test
    void recordsAreSeparatedPerLoan() {
        UUID other = UUID.randomUUID();
        bus.publish(new LateFeeAccrued(loanId, Money.ofMinor(100, TRY), LocalDate.of(2026, 3, 2)));
        bus.publish(new LateFeeAccrued(other, Money.ofMinor(100, TRY), LocalDate.of(2026, 3, 2)));

        assertEquals(1, log.forLoan(loanId).size());
        assertEquals(1, log.forLoan(other).size());
    }

    @Test
    void theReturnedListCannotBeUsedToEditTheLog() {
        bus.publish(new LateFeeAccrued(loanId, Money.ofMinor(100, TRY), LocalDate.of(2026, 3, 2)));

        assertThrows(UnsupportedOperationException.class, () -> log.forLoan(loanId).clear());
        assertEquals(1, log.forLoan(loanId).size());
    }
}
