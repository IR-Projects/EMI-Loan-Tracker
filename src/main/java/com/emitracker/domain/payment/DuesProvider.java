package com.emitracker.domain.payment;

import java.util.UUID;

/** Supplies what a loan currently owes. Implemented later on top of the schedule and ledger. */
@FunctionalInterface
public interface DuesProvider {

    Dues duesFor(UUID loanId);
}
