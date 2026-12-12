package com.emitracker.application;

import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanStatus;

/** Everything the loan page needs. {@code status} is worked out for today, not read from the database. */
public record LoanDetails(Loan loan, LoanStatus status, LoanPosition position) {
}
