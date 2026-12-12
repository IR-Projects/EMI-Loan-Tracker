package com.emitracker.domain.repository;

import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores loans. Money terms (principal, rate, tenure, dates) never change after a loan is
 * saved: changing them means a new schedule, which is what prepayment and rate changes are for.
 * Only the descriptive fields and the lifecycle status can be updated.
 */
public interface LoanRepository {

    void save(Loan loan);

    Optional<Loan> findById(UUID loanId);

    List<Loan> findByUserId(UUID userId);

    List<Loan> findAll();

    void updateStatus(UUID loanId, LoanStatus status);

    void updateDetails(UUID loanId, String name, String description, String lenderName);

    /**
     * Removes the loan and its schedule. Ledger entries are append-only and stay as history.
     */
    void delete(UUID loanId);
}
