package com.emitracker.domain.fee;

import com.emitracker.domain.Money;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.event.LateFeeAccrued;
import com.emitracker.domain.ledger.InMemoryLedgerRepository;
import com.emitracker.domain.ledger.LedgerEntryType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/** Installment due 15 Feb 2026, grace 5 days: the first late day is 21 Feb. */
class FeeAccrualServiceTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final LocalDate DUE = LocalDate.of(2026, 2, 15);
    private static final int GRACE = 5;

    private final UUID loanId = UUID.randomUUID();
    private final InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();
    private final InMemoryEventBus bus = new InMemoryEventBus();
    private final List<LateFeeAccrued> announced = new ArrayList<>();
    private final FeeAccrualService service = new FeeAccrualService(ledger, bus);

    FeeAccrualServiceTest() {
        bus.subscribe(LateFeeAccrued.class, announced::add);
    }

    private static Money tl(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    private Money accrue(LateFeePolicy policy, LocalDate asOf) {
        return service.accrue(loanId, 1, policy, tl(100_000), DUE, GRACE, asOf);
    }

    private Money totalCharged() {
        return ledger.findByLoanId(loanId).stream()
                .filter(e -> e.type() == LedgerEntryType.FEE_ACCRUAL)
                .map(e -> e.amount())
                .reduce(tl(0), Money::plus);
    }

    @Test
    void nothingIsCharged_untilTheGracePeriodHasEnded() {
        LateFeePolicy policy = new DailyAccruingLateFeePolicy(10);

        assertEquals(tl(0), accrue(policy, LocalDate.of(2026, 2, 20))); // last day of grace
        assertEquals(0, ledger.size());
        assertTrue(announced.isEmpty());
    }

    @Test
    void firstLateDay_chargesOneDay_andAnnouncesIt() {
        Money charged = accrue(new DailyAccruingLateFeePolicy(10), LocalDate.of(2026, 2, 21));

        assertEquals(tl(100), charged);
        assertEquals(tl(100), totalCharged());
        assertEquals(1, announced.size());
        assertEquals(tl(100), announced.get(0).amount());
    }

    @Test
    void eachNewDay_addsOnlyTheDifference() {
        LateFeePolicy policy = new DailyAccruingLateFeePolicy(10);

        accrue(policy, LocalDate.of(2026, 2, 21));
        Money second = accrue(policy, LocalDate.of(2026, 2, 22));
        Money fifth = accrue(policy, LocalDate.of(2026, 2, 25));

        assertEquals(tl(100), second);
        assertEquals(tl(300), fifth); // days 3, 4 and 5 charged together
        assertEquals(tl(500), totalCharged()); // 5 late days x 100, never double counted
    }

    @Test
    void runningTheSameDayTwice_chargesOnce() {
        LateFeePolicy policy = new DailyAccruingLateFeePolicy(10);

        accrue(policy, LocalDate.of(2026, 2, 23));
        Money again = accrue(policy, LocalDate.of(2026, 2, 23));

        assertEquals(tl(0), again);
        assertEquals(tl(300), totalCharged());
        assertEquals(1, announced.size());
    }

    @Test
    void flatFee_isChargedOnce_evenIfTheScanKeepsRunning() {
        LateFeePolicy policy = new FlatLateFeePolicy(tl(5_000));

        accrue(policy, LocalDate.of(2026, 2, 21));
        accrue(policy, LocalDate.of(2026, 2, 22));
        accrue(policy, LocalDate.of(2026, 3, 30));

        assertEquals(tl(5_000), totalCharged());
        assertEquals(1, announced.size());
    }

    @Test
    void separateInstallments_areTrackedSeparately() {
        LateFeePolicy policy = new FlatLateFeePolicy(tl(5_000));

        service.accrue(loanId, 1, policy, tl(100_000), DUE, GRACE, LocalDate.of(2026, 2, 21));
        service.accrue(loanId, 2, policy, tl(100_000), LocalDate.of(2026, 3, 15), GRACE, LocalDate.of(2026, 3, 21));

        assertEquals(tl(10_000), totalCharged());
    }

    @Test
    void cappedPolicy_stopsChargingOnceTheCapIsReached() {
        LateFeePolicy policy = new DailyAccruingLateFeePolicy(10, tl(250));

        accrue(policy, LocalDate.of(2026, 2, 23)); // 3 days -> 300, capped at 250
        Money later = accrue(policy, LocalDate.of(2026, 3, 30));

        assertEquals(tl(250), totalCharged());
        assertEquals(tl(0), later);
    }

    @Test
    void feeEntry_carriesADatedIdempotencyKey() {
        accrue(new FlatLateFeePolicy(tl(5_000)), LocalDate.of(2026, 2, 21));

        String key = ledger.findByLoanId(loanId).get(0).idempotencyKey();
        assertEquals("fee:" + loanId + ":1:2026-02-21", key);
    }

    @Test
    void rejectsNegativeOverdueAmountOrGrace() {
        LateFeePolicy policy = new FlatLateFeePolicy(tl(5_000));

        assertThrows(IllegalArgumentException.class,
                () -> service.accrue(loanId, 1, policy, tl(-1), DUE, GRACE, DUE));
        assertThrows(IllegalArgumentException.class,
                () -> service.accrue(loanId, 1, policy, tl(1), DUE, -1, DUE));
    }
}
