package com.emitracker.domain.payment;

import com.emitracker.domain.Money;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.event.PaymentRecorded;
import com.emitracker.domain.ledger.InMemoryLedgerRepository;
import com.emitracker.domain.ledger.LedgerEntry;
import com.emitracker.domain.ledger.LedgerEntryType;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class PaymentServiceTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 3, 1, 12, 0);

    private final UUID loanId = UUID.randomUUID();
    private final InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();
    private final InMemoryEventBus bus = new InMemoryEventBus();
    private final List<PaymentRecorded> announced = new ArrayList<>();
    private final PaymentService service = new PaymentService(ledger, new PaymentAllocator(), bus);
    private final Dues dues = new Dues(tl(500), tl(1_000), tl(9_000));

    PaymentServiceTest() {
        bus.subscribe(PaymentRecorded.class, announced::add);
    }

    private static Money tl(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    private PaymentCommand pay(String key, long amount) {
        return new PaymentCommand(loanId, key, tl(amount), NOW);
    }

    @Test
    void newPayment_isWrittenToTheLedger_splitAndAnnounced() {
        PaymentResult result = service.process(pay("p1", 1_800), dues);

        assertEquals(PaymentResult.Status.RECORDED, result.status());
        assertEquals(new Allocation(tl(500), tl(1_000), tl(300), tl(0)), result.allocation());

        LedgerEntry entry = ledger.findByLoanId(loanId).get(0);
        assertEquals(LedgerEntryType.PAYMENT, entry.type());
        assertEquals(tl(1_800), entry.amount());
        assertEquals("p1", entry.idempotencyKey());

        assertEquals(1, announced.size());
        assertEquals(tl(500), announced.get(0).feesPaid());
        assertEquals(tl(1_000), announced.get(0).interestPaid());
        assertEquals(tl(300), announced.get(0).principalPaid());
    }

    @Test
    void partialPayment_isAcceptedAndSplitInOrder() {
        PaymentResult result = service.process(pay("p1", 200), dues);

        assertEquals(new Allocation(tl(200), tl(0), tl(0), tl(0)), result.allocation());
    }

    @Test
    void sameKeySameAmount_isADuplicate_nothingWrittenOrAnnouncedAgain() {
        service.process(pay("p1", 1_800), dues);

        PaymentResult again = service.process(pay("p1", 1_800), dues);

        assertTrue(again.isDuplicate());
        assertNull(again.allocation());
        assertEquals(1, ledger.size());
        assertEquals(1, announced.size());
    }

    @Test
    void sameKeyDifferentAmount_isRejectedAsAConflict() {
        service.process(pay("p1", 1_800), dues);

        assertThrows(IdempotencyConflictException.class, () -> service.process(pay("p1", 900), dues));
        assertEquals(1, ledger.size());
    }

    @Test
    void differentKeys_areDifferentPayments() {
        service.process(pay("p1", 100), dues);
        service.process(pay("p2", 100), dues);

        assertEquals(2, ledger.size());
        assertEquals(2, announced.size());
    }

    @Test
    void overpayment_isRecordedInFull_withTheExcessReported() {
        PaymentResult result = service.process(pay("p1", 11_000), dues);

        assertEquals(tl(500), result.allocation().excess());
        assertEquals(tl(11_000), ledger.findByLoanId(loanId).get(0).amount());
        assertEquals(tl(500), announced.get(0).excess());
    }

    @Test
    void invalidCommand_isRejectedBeforeAnythingIsWritten() {
        assertThrows(IllegalArgumentException.class, () -> pay(" ", 100));
        assertThrows(IllegalArgumentException.class, () -> pay("p1", 0));
        assertEquals(0, ledger.size());
    }

    @Test
    void ledgerFailure_meansNothingIsAnnounced() {
        PaymentService broken = new PaymentService(new InMemoryLedgerRepository() {
            @Override
            public synchronized void append(LedgerEntry entry) {
                throw new IllegalStateException("database down");
            }
        }, new PaymentAllocator(), bus);

        assertThrows(IllegalStateException.class, () -> broken.process(pay("p1", 100), dues));
        assertTrue(announced.isEmpty());
    }
}
