package com.emitracker.application;

import com.emitracker.domain.Money;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** The home page: what is coming up soon and what is already late. */
public record Dashboard(int loanCount, List<DueItem> upcoming, List<DueItem> overdue) {

    /** @param daysUntilDue negative when the installment is already past its due date */
    public record DueItem(
            UUID loanId,
            String loanName,
            int installmentNumber,
            LocalDate dueDate,
            Money amount,
            long daysUntilDue) {
    }
}
