package com.emitracker.infrastructure.persistence;

import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.Money;
import com.emitracker.domain.RateType;
import com.emitracker.domain.repository.LoanRepository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcLoanRepository implements LoanRepository {

    private static final String SELECT = """
            SELECT id, user_id, name, description, principal_minor, currency, interest_rate_bps,
                   tenure_months, due_day_of_month, grace_period_days, start_date, lender_name,
                   rate_type, status
            FROM loans
            """;

    private static final RowMapper<Loan> MAPPER = (rs, rowNum) -> new Loan(
            rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class),
            rs.getString("name"),
            rs.getString("description"),
            Money.ofMinor(rs.getLong("principal_minor"), Currency.getInstance(rs.getString("currency"))),
            rs.getInt("interest_rate_bps"),
            rs.getInt("tenure_months"),
            rs.getInt("due_day_of_month"),
            rs.getInt("grace_period_days"),
            rs.getDate("start_date").toLocalDate(),
            rs.getString("lender_name"),
            RateType.valueOf(rs.getString("rate_type")),
            LoanStatus.valueOf(rs.getString("status")));

    private final JdbcTemplate jdbc;

    public JdbcLoanRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(Loan loan) {
        jdbc.update("""
                INSERT INTO loans (id, user_id, name, description, principal_minor, currency,
                                   interest_rate_bps, tenure_months, due_day_of_month,
                                   grace_period_days, start_date, lender_name, rate_type, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                loan.getId(), loan.getUserId(), loan.getName(), loan.getDescription(),
                loan.getPrincipal().minorUnits(), loan.getPrincipal().currency().getCurrencyCode(),
                loan.getInterestRateBps(), loan.getTenureMonths(), loan.getDueDayOfMonth(),
                loan.getGracePeriodDays(), Date.valueOf(loan.getStartDate()), loan.getLenderName(),
                loan.getRateType().name(), loan.getStatus().name());
    }

    @Override
    public Optional<Loan> findById(UUID loanId) {
        return jdbc.query(SELECT + " WHERE id = ?", MAPPER, loanId).stream().findFirst();
    }

    @Override
    public List<Loan> findByUserId(UUID userId) {
        return jdbc.query(SELECT + " WHERE user_id = ? ORDER BY name", MAPPER, userId);
    }

    @Override
    public List<Loan> findAll() {
        return jdbc.query(SELECT + " ORDER BY start_date", MAPPER);
    }

    @Override
    public void updateStatus(UUID loanId, LoanStatus status) {
        jdbc.update("UPDATE loans SET status = ? WHERE id = ?", status.name(), loanId);
    }

    @Override
    public void updateDetails(UUID loanId, String name, String description, String lenderName) {
        jdbc.update("UPDATE loans SET name = ?, description = ?, lender_name = ? WHERE id = ?",
                name, description, lenderName, loanId);
    }

    @Override
    public void delete(UUID loanId) {
        jdbc.update("DELETE FROM loans WHERE id = ?", loanId);
    }
}
