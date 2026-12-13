package com.emitracker.web;

import com.emitracker.application.DueDateScanner;
import com.emitracker.application.LoanApplicationService;
import com.emitracker.application.LoanDetails;
import com.emitracker.application.LoanNotFoundException;
import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.Money;
import com.emitracker.domain.audit.InMemoryAuditLog;
import com.emitracker.domain.ledger.LedgerRepository;
import com.emitracker.domain.notification.InMemoryNotificationSender;
import com.emitracker.domain.payment.IdempotencyConflictException;
import com.emitracker.domain.payment.PaymentResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Locale;
import java.util.UUID;

/**
 * Pages for the payments and operations side. The controller only translates between HTTP and
 * {@link LoanApplicationService}; every rule lives below it.
 */
@Controller
public class LoanController {

    private final LoanApplicationService loans;
    private final DueDateScanner scanner;
    private final LedgerRepository ledger;
    private final InMemoryNotificationSender notifications;
    private final InMemoryAuditLog audit;
    private final DemoUser user;
    private final Clock clock;
    private final boolean demoMode;

    public LoanController(LoanApplicationService loans, DueDateScanner scanner, LedgerRepository ledger,
                          InMemoryNotificationSender notifications, InMemoryAuditLog audit,
                          DemoUser user, Clock clock,
                          @Value("${emitracker.demo:false}") boolean demoMode) {
        this.loans = loans;
        this.scanner = scanner;
        this.ledger = ledger;
        this.notifications = notifications;
        this.audit = audit;
        this.user = user;
        this.clock = clock;
        this.demoMode = demoMode;
    }

    @GetMapping("/")
    String index(Model model) {
        UUID userId = user.id();
        model.addAttribute("loans", loans.listLoans(userId));
        model.addAttribute("dashboard", loans.dashboard(userId));
        model.addAttribute("demoMode", demoMode);
        return "index";
    }

    @GetMapping("/loans/{id}")
    String loan(@PathVariable UUID id, Model model) {
        LoanDetails details;
        try {
            details = loans.getDetails(user.id(), id);
        } catch (LoanNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no such loan");
        }
        model.addAttribute("details", details);
        model.addAttribute("statusLabel", label(details.status()));
        model.addAttribute("dues", details.position().dues());
        model.addAttribute("ledger", ledger.findByLoanId(id));
        model.addAttribute("notifications",
                notifications.getSent().stream().filter(n -> n.loanId().equals(id)).toList());
        model.addAttribute("audit", audit.forLoan(id));
        // One key per rendered form: pressing "Pay" twice sends the same key, so it is recorded once.
        model.addAttribute("paymentKey", UUID.randomUUID().toString());
        return "loan";
    }

    @PostMapping("/loans/{id}/pay")
    String pay(@PathVariable UUID id, @RequestParam String key, @RequestParam BigDecimal amount,
               RedirectAttributes redirect) {
        try {
            Currency currency = loans.getDetails(user.id(), id).loan().getPrincipal().currency();
            long minor = amount.movePointRight(currency.getDefaultFractionDigits()).longValueExact();
            PaymentResult result = loans.recordPayment(user.id(), id, Money.ofMinor(minor, currency), key);
            redirect.addFlashAttribute("message", result.isDuplicate()
                    ? "That payment was already recorded, nothing was charged twice."
                    : "Payment recorded.");
        } catch (LoanNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no such loan");
        } catch (ArithmeticException e) {
            redirect.addFlashAttribute("error", "Amount has too many decimals.");
        } catch (IllegalArgumentException | IllegalStateException | IdempotencyConflictException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/loans/" + id;
    }

    /** Runs the daily scan now, so the demo does not have to wait until 06:00. */
    @PostMapping("/scan")
    String scanNow(RedirectAttributes redirect) {
        var report = scanner.scan(LocalDate.now(clock));
        redirect.addFlashAttribute("message", "Scan done: " + report.loansChecked() + " loans checked, "
                + report.feesPosted() + " fees posted, " + report.statusChanges() + " status changes.");
        return "redirect:/";
    }

    static String label(LoanStatus status) {
        String lower = status.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
