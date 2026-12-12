package com.emitracker.config;

import com.emitracker.application.DueDateScanner;
import com.emitracker.application.LedgerDuesProvider;
import com.emitracker.application.LoanApplicationService;
import com.emitracker.application.LoanStatusRefresher;
import com.emitracker.domain.LoanFactory;
import com.emitracker.domain.audit.AuditLogger;
import com.emitracker.domain.audit.InMemoryAuditLog;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.fee.DailyAccruingLateFeePolicy;
import com.emitracker.domain.fee.FeeAccrualService;
import com.emitracker.domain.fee.LateFeePolicy;
import com.emitracker.domain.ledger.LedgerRepository;
import com.emitracker.domain.notification.InMemoryNotificationSender;
import com.emitracker.domain.notification.NotificationDispatcher;
import com.emitracker.domain.payment.PaymentAllocator;
import com.emitracker.domain.payment.PaymentService;
import com.emitracker.domain.repository.LoanRepository;
import com.emitracker.domain.repository.ScheduleRepository;
import com.emitracker.domain.schedule.AmortizationEngine;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

/**
 * Wires the plain-Java domain and application classes together. The domain itself knows nothing
 * about Spring; this is the only place where the pieces are assembled.
 */
@Configuration
@EnableScheduling
public class ApplicationConfig {

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }

    @Bean
    public LoanFactory loanFactory() {
        return new LoanFactory();
    }

    @Bean
    public AmortizationEngine amortizationEngine() {
        return new AmortizationEngine();
    }

    @Bean
    public InMemoryNotificationSender notificationSender() {
        return new InMemoryNotificationSender();
    }

    @Bean
    public InMemoryAuditLog auditLog() {
        return new InMemoryAuditLog();
    }

    /** One in-process event bus; notifications and the audit log subscribe to it. */
    @Bean
    public InMemoryEventBus eventBus(InMemoryNotificationSender sender, InMemoryAuditLog auditLog) {
        InMemoryEventBus bus = new InMemoryEventBus();
        new NotificationDispatcher(sender).register(bus);
        new AuditLogger(auditLog).register(bus);
        return bus;
    }

    @Bean
    public PaymentService paymentService(LedgerRepository ledger, InMemoryEventBus bus) {
        return new PaymentService(ledger, new PaymentAllocator(), bus);
    }

    @Bean
    public FeeAccrualService feeAccrualService(LedgerRepository ledger, InMemoryEventBus bus) {
        return new FeeAccrualService(ledger, bus);
    }

    /** Late fee: this many basis points of the overdue amount for every day past the grace period. */
    @Bean
    public LateFeePolicy lateFeePolicy(@Value("${emi.late-fee.daily-bps:10}") long dailyBps) {
        return new DailyAccruingLateFeePolicy(dailyBps);
    }

    @Bean
    public LoanStatusRefresher loanStatusRefresher(LoanRepository loans, InMemoryEventBus bus) {
        return new LoanStatusRefresher(loans, bus);
    }

    @Bean
    public LoanApplicationService loanApplicationService(
            LoanRepository loans, ScheduleRepository schedules, LedgerRepository ledger,
            LoanFactory factory, AmortizationEngine engine, PaymentService payments,
            LoanStatusRefresher refresher, Clock clock) {
        return new LoanApplicationService(loans, schedules, ledger, factory, engine, payments, refresher, clock);
    }

    @Bean
    public LedgerDuesProvider duesProvider(LoanRepository loans, ScheduleRepository schedules,
                                           LedgerRepository ledger, Clock clock) {
        return new LedgerDuesProvider(loans, schedules, ledger, clock);
    }

    @Bean
    public DueDateScanner dueDateScanner(LoanRepository loans, ScheduleRepository schedules,
                                         LedgerRepository ledger, FeeAccrualService fees,
                                         LateFeePolicy policy, LoanStatusRefresher refresher) {
        return new DueDateScanner(loans, schedules, ledger, fees, policy, refresher);
    }
}
