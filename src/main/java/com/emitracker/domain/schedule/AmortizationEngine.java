package com.emitracker.domain.schedule;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

import com.emitracker.domain.Loan;
import com.emitracker.domain.Money;
import com.emitracker.domain.rate.FixedRateStrategy;
import com.emitracker.domain.rate.RateStrategy;

/**
 * Generates and regenerates amortization schedules.
 *
 * <p>Rules:
 * <ul>
 *   <li>The rate for each installment comes from a {@link RateStrategy}, asked for the
 *       installment's due date. When the rate changes, the EMI is recomputed on the remaining
 *       balance and the remaining months.</li>
 *   <li>Due dates follow the loan's {@code dueDayOfMonth}, clamped to the month's last day
 *       (31 becomes 28/29/30). The first installment falls in the month after the start month.</li>
 *   <li>The last installment repays whatever principal is left, so the principal of all
 *       installments adds up exactly to the loan amount.</li>
 *   <li>Rounding uses {@link Money#ROUNDING}; each EMI and each month's interest is rounded once.</li>
 * </ul>
 */
public class AmortizationEngine {

    /** 10,000 basis points per 1.00, times 12 months. */
    private static final BigDecimal BPS_PER_YEAR_MONTHS = BigDecimal.valueOf(120_000);

    /**
     * Generates a schedule using the loan's own stored rate as a fixed rate. For floating-rate
     * loans, use {@link #generate(Loan, RateStrategy)}.
     */
    public Schedule generate(Loan loan) {
        return generate(loan, new FixedRateStrategy(loan.getInterestRateBps()));
    }

    public Schedule generate(Loan loan, RateStrategy rates) {
        Objects.requireNonNull(loan, "loan must not be null");
        Objects.requireNonNull(rates, "rates must not be null");
        List<Installment> installments = build(
                loan.getPrincipal(), loan.getStartDate(), loan.getDueDayOfMonth(),
                1, loan.getTenureMonths(), rates);
        return new Schedule(loan.getId(), installments);
    }

    /** Regenerates after a prepayment or a rate change, using one fixed rate from now on. */
    public Schedule regenerate(
            Loan originalLoan,
            Schedule oldSchedule,
            int paidInstallmentsCount,
            Money prepayment,
            int newInterestRateBps) {
        return regenerate(originalLoan, oldSchedule, paidInstallmentsCount, prepayment,
                new FixedRateStrategy(newInterestRateBps));
    }

    /**
     * Regenerates the unpaid installments of a loan after a prepayment or a rate change. Paid
     * installments are kept exactly as they were; the tenure stays the same.
     */
    public Schedule regenerate(
            Loan originalLoan,
            Schedule oldSchedule,
            int paidInstallmentsCount,
            Money prepayment,
            RateStrategy rates) {

        Objects.requireNonNull(originalLoan, "originalLoan must not be null");
        Objects.requireNonNull(oldSchedule, "oldSchedule must not be null");
        Objects.requireNonNull(prepayment, "prepayment must not be null");
        Objects.requireNonNull(rates, "rates must not be null");
        if (paidInstallmentsCount < 0) {
            throw new IllegalArgumentException("paidInstallmentsCount must be >= 0");
        }

        if (paidInstallmentsCount >= oldSchedule.size()) {
            // Loan is fully paid off.
            return oldSchedule;
        }

        Money remainingPrincipal = paidInstallmentsCount == 0
                ? originalLoan.getPrincipal()
                : oldSchedule.getInstallments().get(paidInstallmentsCount - 1).balanceAfter();

        Money newPrincipal = remainingPrincipal.minus(prepayment);
        if (newPrincipal.isNegative() || newPrincipal.isZero()) {
            throw new IllegalArgumentException(
                    "Prepayment cannot be equal to or greater than the remaining principal");
        }

        List<Installment> combined = new ArrayList<>(
                oldSchedule.getInstallments().subList(0, paidInstallmentsCount));
        combined.addAll(build(
                newPrincipal, originalLoan.getStartDate(), originalLoan.getDueDayOfMonth(),
                paidInstallmentsCount + 1, originalLoan.getTenureMonths(), rates));

        return new Schedule(originalLoan.getId(), combined);
    }

    // ------------------------------------------------------------------ core

    /** Builds installments {@code firstNumber..lastNumber} that repay {@code principal}. */
    private List<Installment> build(
            Money principal, LocalDate startDate, int dueDayOfMonth,
            int firstNumber, int lastNumber, RateStrategy rates) {

        Currency currency = principal.currency();
        long remaining = principal.minorUnits();
        List<Installment> result = new ArrayList<>();

        int currentRateBps = -1;
        long emi = 0;

        for (int number = firstNumber; number <= lastNumber; number++) {
            LocalDate dueDate = dueDateFor(startDate, dueDayOfMonth, number);
            int rateBps = rates.rateBpsAt(dueDate);

            // First installment, or the rate changed: EMI on what is left over the months left.
            if (rateBps != currentRateBps) {
                emi = calculateEmi(remaining, lastNumber - number + 1, rateBps);
                currentRateBps = rateBps;
            }

            long interest = calculateInterest(remaining, rateBps);

            long principalPart;
            if (number == lastNumber) {
                principalPart = remaining; // absorbs the rounding remainder
            } else {
                principalPart = Math.max(0, Math.min(emi - interest, remaining));
            }
            remaining -= principalPart;

            result.add(new Installment(
                    number,
                    dueDate,
                    Money.ofMinor(principalPart, currency),
                    Money.ofMinor(interest, currency),
                    Money.ofMinor(remaining, currency)));
        }
        return result;
    }

    /**
     * Due date of installment {@code number}: the loan's due day in the month that is
     * {@code number} months after the start month, clamped to that month's length.
     */
    static LocalDate dueDateFor(LocalDate startDate, int dueDayOfMonth, int number) {
        YearMonth month = YearMonth.from(startDate).plusMonths(number);
        return month.atDay(Math.min(dueDayOfMonth, month.lengthOfMonth()));
    }

    /** EMI = P * r * (1+r)^n / ((1+r)^n - 1), r = bps / 120,000. Interest-free: P / n. */
    private long calculateEmi(long principalMinor, int months, int rateBps) {
        if (rateBps == 0) {
            return principalMinor / months;
        }
        BigDecimal p = BigDecimal.valueOf(principalMinor);
        BigDecimal r = BigDecimal.valueOf(rateBps).divide(BPS_PER_YEAR_MONTHS, MathContext.DECIMAL128);
        BigDecimal compound = BigDecimal.ONE.add(r).pow(months, MathContext.DECIMAL128);
        return p.multiply(r).multiply(compound)
                .divide(compound.subtract(BigDecimal.ONE), 0, Money.ROUNDING)
                .longValueExact();
    }

    /** One month of interest on {@code balanceMinor}: balance * bps / 120,000, rounded once. */
    private long calculateInterest(long balanceMinor, int rateBps) {
        return BigDecimal.valueOf(balanceMinor)
                .multiply(BigDecimal.valueOf(rateBps))
                .divide(BPS_PER_YEAR_MONTHS, 0, Money.ROUNDING)
                .longValueExact();
    }
}