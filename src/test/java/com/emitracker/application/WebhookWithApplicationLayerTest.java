package com.emitracker.application;

import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanFactory;
import com.emitracker.domain.Money;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.fee.DailyAccruingLateFeePolicy;
import com.emitracker.domain.fee.FeeAccrualService;
import com.emitracker.domain.ledger.InMemoryLedgerRepository;
import com.emitracker.domain.ledger.LedgerEntryType;
import com.emitracker.domain.notification.InMemoryNotificationSender;
import com.emitracker.domain.notification.NotificationDispatcher;
import com.emitracker.domain.payment.PaymentAllocator;
import com.emitracker.domain.payment.PaymentResult;
import com.emitracker.domain.payment.PaymentService;
import com.emitracker.domain.payment.webhook.WebhookHandler;
import com.emitracker.domain.payment.webhook.WebhookPayload;
import com.emitracker.domain.payment.webhook.WebhookRejectedException;
import com.emitracker.domain.payment.webhook.WebhookSignatureVerifier;
import com.emitracker.domain.schedule.AmortizationEngine;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that the payments side (webhook, payment service, fees, notifications) works together
 * with the application layer (loans, schedules, {@link LoanPosition}, scanner).
 */
class WebhookWithApplicationLayerTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final byte[] SECRET = "test-secret".getBytes(StandardCharsets.UTF_8);

    private final UUID userId = UUID.randomUUID();
    private final TestClock clock = new TestClock(LocalDate.of(2026, 1, 15));
    private final InMemoryLoanRepository loans = new InMemoryLoanRepository();
    private final InMemoryScheduleRepository schedules = new InMemoryScheduleRepository();
    private final InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();
    private final InMemoryEventBus bus = new InMemoryEventBus();
    private final InMemoryNotificationSender sender = new InMemoryNotificationSender();
    private final PaymentService payments = new PaymentService(ledger, new PaymentAllocator(), bus);
    private final LoanStatusRefresher refresher = new LoanStatusRefresher(loans, bus);
    private final LoanApplicationService service = new LoanApplicationService(
            loans, schedules, ledger, new LoanFactory(), new AmortizationEngine(), payments, refresher, clock);
    private final LedgerDuesProvider dues = new LedgerDuesProvider(loans, schedules, ledger, clock);
    private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(SECRET);
    private final WebhookHandler webhook = new WebhookHandler(verifier, payments, dues, clock, Duration.ofMinutes(5));
    private final DueDateScanner scanner = new DueDateScanner(loans, schedules, ledger,
            new FeeAccrualService(ledger, bus), new DailyAccruingLateFeePolicy(10), refresher);

    {
        new NotificationDispatcher(sender).register(bus);
    }

    private Money m(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    private Loan openLoan() {
        return service.createLoan(new CreateLoanCommand(userId, "Car", null, m(1_000_000),
                1200, 12, 15, 5, LocalDate.of(2026, 1, 15), "Bank"));
    }

    private WebhookPayload signed(String eventId, UUID loanId, long amountMinor) {
        long ts = clock.instant().atOffset(ZoneOffset.UTC).toEpochSecond();
        return new WebhookPayload(eventId, loanId, amountMinor, "TRY", ts,
                verifier.sign(eventId, loanId, amountMinor, "TRY", ts));
    }

    private long paymentEntries(UUID loanId) {
        return ledger.findByLoanId(loanId).stream().filter(e -> e.type() == LedgerEntryType.PAYMENT).count();
    }

    @Test
    void aWebhookPayment_isVisibleToTheApplicationLayer() {
        Loan loan = openLoan();
        clock.setDay(LocalDate.of(2026, 2, 16));
        long installment = service.getDetails(userId, loan.getId()).position().installments().get(0).totalDue().minorUnits();

        PaymentResult result = webhook.handle(signed("evt-1", loan.getId(), installment));

        assertEquals(PaymentResult.Status.RECORDED, result.status());
        LoanPosition position = service.getDetails(userId, loan.getId()).position();
        assertEquals(LoanPosition.InstallmentStatus.PAID, position.installments().get(0).status());
    }

    @Test
    void theSameWebhookTwice_isRecordedOnce() {
        Loan loan = openLoan();
        clock.setDay(LocalDate.of(2026, 2, 16));

        webhook.handle(signed("evt-1", loan.getId(), 10_000));
        PaymentResult second = webhook.handle(signed("evt-1", loan.getId(), 10_000));

        assertTrue(second.isDuplicate());
        assertEquals(1, paymentEntries(loan.getId()));
    }

    @Test
    void aForgedWebhook_changesNothing() {
        Loan loan = openLoan();
        WebhookPayload good = signed("evt-1", loan.getId(), 10_000);
        WebhookPayload forged = new WebhookPayload(good.eventId(), good.loanId(), 99_999_999,
                good.currency(), good.timestampEpochSeconds(), good.signature());

        assertThrows(WebhookRejectedException.class, () -> webhook.handle(forged));
        assertEquals(0, paymentEntries(loan.getId()));
    }

    @Test
    void aWebhookForAnUnknownLoan_isRejectedByTheApplicationLayer() {
        assertThrows(LoanNotFoundException.class, () -> webhook.handle(signed("evt-1", UUID.randomUUID(), 10_000)));
    }

    @Test
    void afterAWebhookPayment_theScannerStopsChargingFeesOnThatInstallment() {
        Loan loan = openLoan();
        clock.setDay(LocalDate.of(2026, 2, 25)); // installment 1 (15 Feb) is past its grace period
        long installment = service.getDetails(userId, loan.getId()).position().installments().get(0).totalDue().minorUnits();
        webhook.handle(signed("evt-1", loan.getId(), installment));

        ScanReport report = scanner.scan(LocalDate.of(2026, 2, 25));

        assertEquals(0, report.feesPosted());
    }

    @Test
    void anUnpaidInstallment_getsAFee_andTheCustomerIsToldAboutIt() {
        Loan loan = openLoan();
        clock.setDay(LocalDate.of(2026, 2, 25));

        ScanReport report = scanner.scan(LocalDate.of(2026, 2, 25));

        assertEquals(1, report.feesPosted());
        assertTrue(sender.getSent().stream().anyMatch(n -> n.subject().equals("Late fee added")));
        assertEquals(LedgerEntryType.FEE_ACCRUAL,
                ledger.findByLoanId(loan.getId()).get(ledger.findByLoanId(loan.getId()).size() - 1).type());
    }
}
