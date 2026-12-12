package com.emitracker.application;

import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.Money;

import java.time.LocalDate;
import java.util.UUID;

/** One row of the loans list. {@code nextDueDate} and {@code nextDueAmount} are null once the loan is paid off. */
public record LoanSummary(
        UUID id,
        String name,
        String lenderName,
        LoanStatus status,
        LocalDate nextDueDate,
        Money nextDueAmount,
        Money outstanding) {
}
