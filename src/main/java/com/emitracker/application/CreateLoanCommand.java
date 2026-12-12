package com.emitracker.application;

import com.emitracker.domain.Money;

import java.time.LocalDate;
import java.util.UUID;

/** Everything needed to open a fixed-rate loan. */
public record CreateLoanCommand(
        UUID userId,
        String name,
        String description,
        Money principal,
        int annualRateBps,
        int tenureMonths,
        int dueDayOfMonth,
        int gracePeriodDays,
        LocalDate startDate,
        String lenderName) {
}
