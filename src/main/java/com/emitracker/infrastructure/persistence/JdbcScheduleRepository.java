package com.emitracker.infrastructure.persistence;

import com.emitracker.domain.Money;
import com.emitracker.domain.repository.ScheduleRepository;
import com.emitracker.domain.schedule.Installment;
import com.emitracker.domain.schedule.Schedule;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcScheduleRepository implements ScheduleRepository {

    private final JdbcTemplate jdbc;

    public JdbcScheduleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void save(Schedule schedule) {
        UUID loanId = schedule.getLoanId();
        jdbc.update("DELETE FROM schedule_items WHERE loan_id = ?", loanId);
        for (Installment i : schedule.getInstallments()) {
            jdbc.update("""
                    INSERT INTO schedule_items (loan_id, installment_no, due_date, principal_minor,
                                                interest_minor, balance_after_minor, currency)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    loanId, i.number(), Date.valueOf(i.dueDate()), i.principal().minorUnits(),
                    i.interest().minorUnits(), i.balanceAfter().minorUnits(),
                    i.principal().currency().getCurrencyCode());
        }
    }

    @Override
    public Optional<Schedule> findByLoanId(UUID loanId) {
        List<Installment> installments = jdbc.query("""
                SELECT installment_no, due_date, principal_minor, interest_minor,
                       balance_after_minor, currency
                FROM schedule_items
                WHERE loan_id = ?
                ORDER BY installment_no
                """,
                (rs, rowNum) -> {
                    Currency currency = Currency.getInstance(rs.getString("currency"));
                    return new Installment(
                            rs.getInt("installment_no"),
                            rs.getDate("due_date").toLocalDate(),
                            Money.ofMinor(rs.getLong("principal_minor"), currency),
                            Money.ofMinor(rs.getLong("interest_minor"), currency),
                            Money.ofMinor(rs.getLong("balance_after_minor"), currency));
                },
                loanId);
        if (installments.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Schedule(loanId, installments));
    }
}
