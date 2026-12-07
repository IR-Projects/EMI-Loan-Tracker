package com.emitracker.domain;

import com.emitracker.domain.audit.AuditLogger;
import com.emitracker.domain.audit.InMemoryAuditLog;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.fee.DailyAccruingLateFeePolicy;
import com.emitracker.domain.fee.FeeAccrualService;
import com.emitracker.domain.ledger.InMemoryLedgerRepository;
import com.emitracker.domain.loan.ScheduleLoanContext;
import com.emitracker.domain.loan.state.ActiveState;
import com.emitracker.domain.loan.state.DueState;
import com.emitracker.domain.loan.state.OverdueState;
import com.emitracker.domain.notification.InMemoryNotificationSender;
import com.emitracker.domain.notification.NotificationDispatcher;
import com.emitracker.domain.payment.Dues;
import com.emitracker.domain.payment.PaymentAllocator;
import com.emitracker.domain.payment.PaymentResult;
import com.emitracker.domain.payment.PaymentService;
import com.emitracker.domain.payment.webhook.WebhookHandler;
import com.emitracker.domain.payment.webhook.WebhookPayload;
import com.emitracker.domain.payment.webhook.WebhookSignatureVerifier;
import com.emitracker.domain.schedule.AmortizationEngine;
import com.emitracker.domain.schedule.Installment;
import com.emitracker.domain.schedule.Schedule;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/**
 * One loan, from creation to a late payment, through every part of the system:
 * amortization engine, lifecycle states, late fees, webhook payment, ledger, notifications, audit.
 */
class LoanLifecycleFlowTest {

    private static final Currency TRY = Currency.getInstance("TRY");

    @Test
    void aLoanGoesLate_isChargedAFee_isPaidByWebhook_andEverythingIsRecorded() {
        // --- a real loan and its generated schedule ---
        Loan loan = Loan.builder()
                .userId(java.util.UUID.randomUUID()).name("Car loan")
                .principal(Money.ofMinor(1_000_000, TRY)).interestRateBps(1200)
                .tenureMonths(12).dueDayOfMonth(15).gracePeriodDays(5)
                .startDate(LocalDate.of(2026, 1, 15)).lenderName("Test Bank").rateType(RateType.FIXED)
                .build();
        Schedule schedule = new AmortizationEngine().generate(loan);
        Installment first = schedule.getInstallments().get(0); // due 15 Feb 2026

        // --- wire everything to one event bus ---
        InMemoryEventBus bus = new InMemoryEventBus();
        InMemoryNotificationSender sender = new InMemoryNotificationSender();
        new NotificationDispatcher(sender).register(bus);
        InMemoryAuditLog auditLog = new InMemoryAuditLog();
        new AuditLogger(auditLog).register(bus);

        InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();
        FeeAccrualService fees = new FeeAccrualService(ledger, bus);
        PaymentService payments = new PaymentService(ledger, new PaymentAllocator(), bus);
        ScheduleLoanContext context = new ScheduleLoanContext(schedule, 5, 30, LocalDate.of(2026, 2, 1), bus);

        // --- time passes: the first installment becomes due, then overdue ---
        context.advanceTo(LocalDate.of(2026, 2, 15));
        assertSame(DueState.INSTANCE, context.getState());
        context.advanceTo(LocalDate.of(2026, 2, 23));
        assertSame(OverdueState.INSTANCE, context.getState());

        // --- 3 late days at 10 bps/day on the installment ---
        Money overdue = first.totalDue();
        DailyAccruingLateFeePolicy policy = new DailyAccruingLateFeePolicy(10);
        Money fee = fees.accrue(loan.getId(), first.number(), policy,
                overdue, first.dueDate(), 5, LocalDate.of(2026, 2, 23));
        assertEquals(overdue.multiplyByBps(30), fee);
        // running the scan again the same day changes nothing
        assertEquals(Money.zero(TRY), fees.accrue(loan.getId(), first.number(), policy,
                overdue, first.dueDate(), 5, LocalDate.of(2026, 2, 23)));

        // --- the borrower pays through the provider; the webhook arrives twice ---
        WebhookSignatureVerifier verifier = new WebhookSignatureVerifier("secret".getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.parse("2026-02-23T09:00:00Z");
        Dues dues = new Dues(fee, first.interest(), first.principal());
        WebhookHandler webhook = new WebhookHandler(verifier, payments, id -> dues,
                Clock.fixed(now, ZoneOffset.UTC), Duration.ofMinutes(5));
        Money total = dues.total();
        String sig = verifier.sign("evt-42", loan.getId(), total.minorUnits(), "TRY", now.getEpochSecond());
        WebhookPayload payload = new WebhookPayload("evt-42", loan.getId(), total.minorUnits(), "TRY",
                now.getEpochSecond(), sig);

        assertEquals(PaymentResult.Status.RECORDED, webhook.handle(payload).status());
        assertEquals(PaymentResult.Status.DUPLICATE, webhook.handle(payload).status());

        context.payInstallment(first.number());
        assertSame(ActiveState.INSTANCE, context.getState());

        // --- what the system remembers ---
        // ledger: exactly one fee entry and one payment entry (the duplicate wrote nothing)
        assertEquals(2, ledger.size());

        // notifications: Due, Overdue, late fee, payment receipt, back to Active
        List<String> subjects = sender.getSent().stream().map(n -> n.subject()).collect(Collectors.toList());
        assertEquals(List.of("Loan status: Due", "Loan status: Overdue", "Late fee added",
                "Payment received", "Loan status: Active"), subjects);

        // audit: the same five events, in order, none lost
        List<String> audited = auditLog.forLoan(loan.getId()).stream()
                .map(r -> r.eventType()).collect(Collectors.toList());
        assertEquals(List.of("LoanStateChanged", "LoanStateChanged", "LateFeeAccrued",
                "PaymentRecorded", "LoanStateChanged"), audited);

        assertTrue(bus.getDeliveryFailures().isEmpty());
    }
}
