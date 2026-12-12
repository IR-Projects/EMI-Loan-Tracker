# ADR 0005: Derive balances and installment status instead of storing them

**Status:** Accepted
**Date:** 2026-12-11

## Context
The screens show how much is still owed, which installments are paid, waiting or overdue, and
the loan's lifecycle state. The first idea is a `balance` column on the loan and a `paid` flag on
every installment, updated by each payment.

## Options considered
1. **Mutable balance and paid flags.** Fast to read, but every payment, fee, reversal or crash
   has to update several places consistently. Two requests at once, or a failure half-way,
   leaves numbers that disagree with the ledger and cannot be repaired from it.
2. **Derive everything from the schedule and the append-only ledger** each time it is needed.
3. **Derive, but cache the result.**

## Decision
Option 2 for everything the screens show, with one cache (option 3) for the lifecycle status.

`LoanPosition` takes the loan, its schedule and its ledger entries and works out, for a given
day: what each installment has received, its status (`PAID`, `WAITING`, `DUE`, `OVERDUE`), the
amount still owed, the principal still outstanding and what the next payment will clear.
The rule is simple and written once: **all payments together are applied first to late fees,
then to the installments in order.** This matches the allocation order of ADR 0004.

The lifecycle state (Active, Due, Overdue, Delinquent, Closed) is worked out by replaying the
State machine over the schedule (`LoanStatusRefresher`). The `status` column on `loans` is only
a cache: it is refreshed after every payment and by the daily scan, and a change is announced
once as a `LoanStateChanged` event. Screens never trust the cache; they re-derive it.

## Consequences
- The ledger is the single source of truth; the balance can never drift from it.
- Corrections are new ledger entries, never edits.
- Cost: each page load reads the schedule and ledger of the loan and recomputes. Loans have
  tens of entries, so this is cheap here; a materialised view or snapshot would be the next step.
- A payment is not tied to one installment. It is applied cumulatively, so paying early or
  paying more than one installment just fills the next ones. Overpayment is rejected in the
  application service; a prepayment feature would use `AmortizationEngine.regenerate`.
