package com.emitracker.web;

import com.emitracker.config.DemoDataLoader;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Demo only: wipes the demo user's loans and payment history and creates a fresh demo loan.
 *
 * <p>The ledger is append-only for the application, so this deliberately goes around it with
 * plain SQL. That is why the controller exists only while {@code emitracker.demo=true}; with the
 * property off, the bean and the URL do not exist.
 */
@Controller
@ConditionalOnProperty(name = "emitracker.demo", havingValue = "true")
public class DemoResetController {

    private final JdbcTemplate jdbc;
    private final DemoUser user;
    private final DemoDataLoader loader;

    public DemoResetController(JdbcTemplate jdbc, DemoUser user, DemoDataLoader loader) {
        this.jdbc = jdbc;
        this.user = user;
        this.loader = loader;
    }

    @PostMapping("/demo/reset")
    @Transactional
    String reset(RedirectAttributes redirect) {
        // Ledger rows have no foreign key to loans, so they go first, while the loans still exist.
        jdbc.update("DELETE FROM ledger_entries WHERE loan_id IN (SELECT id FROM loans WHERE user_id = ?)",
                user.id());
        // schedule_items are removed by ON DELETE CASCADE.
        jdbc.update("DELETE FROM loans WHERE user_id = ?", user.id());
        loader.seed();
        redirect.addFlashAttribute("message", "Demo reset: a fresh demo loan is ready.");
        return "redirect:/";
    }
}
