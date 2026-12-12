# ADR 0006: The daily due-date scan is idempotent and isolates failures

**Status:** Accepted
**Date:** 2026-12-11

## Context
Once a day the system must charge late fees on overdue installments and move loans along their
lifecycle (Active, Due, Overdue, Delinquent). Schedulers misfire: a job can run twice, be
restarted half-way, or be triggered by hand for a past date during a demo.

## Options considered
1. **Charge a fixed fee each run.** Running twice charges twice.
2. **Remember "last scanned date" and skip.** Extra state that can itself be wrong or lost.
3. **Make every step safe to repeat**, and handle each loan on its own.

## Decision
Option 3, in `DueDateScanner.scan(LocalDate today)`:
- **Fees by difference.** `FeeAccrualService` works out the total late fee owed up to `today`
  and posts only what is not charged yet. The ledger key includes loan, installment and date,
  so a second run on the same day posts nothing (ADR 0002).
- **Status only when it changes.** `LoanStatusRefresher` saves the new lifecycle state and
  publishes the event only if it differs from the stored one, so notifications are not repeated.
- **One loan at a time.** An exception on one loan is recorded in the `ScanReport` and never
  stops the others. Closed loans are skipped.
- **The date is a parameter.** `ScheduledScan` calls it with today's date at 06:00
  (`emi.scan.cron`); tests and demos can pass any date.

## Consequences
- Running the scan twice, late, or for the same day again is harmless.
- Fees follow the policy: 0.10% of the overdue amount per day past the grace period
  (`emi.late-fee.daily-bps`), applied to what is still unpaid.
- Cost: every run recomputes each open loan. For millions of loans, scanning would be
  partitioned by due date and batched, which the `(due_date)` index on `schedule_items` is for.
