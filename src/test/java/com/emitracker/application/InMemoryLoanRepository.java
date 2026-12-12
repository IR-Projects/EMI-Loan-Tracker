package com.emitracker.application;

import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.repository.LoanRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Test double for {@link LoanRepository}. */
class InMemoryLoanRepository implements LoanRepository {

    private final Map<UUID, Loan> loans = new LinkedHashMap<>();

    @Override
    public void save(Loan loan) {
        loans.put(loan.getId(), loan);
    }

    @Override
    public Optional<Loan> findById(UUID loanId) {
        return Optional.ofNullable(loans.get(loanId));
    }

    @Override
    public List<Loan> findByUserId(UUID userId) {
        return loans.values().stream().filter(l -> l.getUserId().equals(userId)).toList();
    }

    @Override
    public List<Loan> findAll() {
        return new ArrayList<>(loans.values());
    }

    @Override
    public void updateStatus(UUID loanId, LoanStatus status) {
        loans.computeIfPresent(loanId, (id, loan) -> loan.withStatus(status));
    }

    @Override
    public void updateDetails(UUID loanId, String name, String description, String lenderName) {
        loans.computeIfPresent(loanId, (id, l) -> new Loan(
                l.getId(), l.getUserId(), name, description, l.getPrincipal(), l.getInterestRateBps(),
                l.getTenureMonths(), l.getDueDayOfMonth(), l.getGracePeriodDays(), l.getStartDate(),
                lenderName, l.getRateType(), l.getStatus()));
    }

    @Override
    public void delete(UUID loanId) {
        loans.remove(loanId);
    }
}
