# ADR 0001: Store money as whole minor units and round half up, once per calculation

**Status:** Accepted
**Date:** 2026-12-11

## Context
A loan system adds, splits and re-adds money thousands of times. If a figure is wrong by one
unit of the smallest coin, the schedule no longer adds up to the loan amount and the ledger no
longer matches the schedule. Interest and late fees also produce fractions of a minor unit that
have to go somewhere.

## Options considered
1. **`double`.** Simple, but binary floating point cannot represent most decimal amounts
   exactly, so errors accumulate (`0.1 + 0.2 != 0.3`).
2. **`BigDecimal` everywhere.** Exact, but every amount carries a scale, equality depends on
   scale (`1.0` is not `1.00`), and nothing stops a fraction of a cent from being stored.
3. **`long` minor units (kuruş / cents) wrapped in a `Money` value object.** Exact, compared
   by value, maps directly to a `bigint` column, and a fraction of a unit cannot exist.

## Decision
Option 3. `Money` is immutable, holds `long minorUnits` plus a `Currency`, refuses to mix
currencies and uses exact arithmetic (`Math.addExact` and friends) so overflow fails loudly.
Rates are whole **basis points** (1200 = 12.00%).

Fractions appear only when a rate is applied, and they are rounded **half up** (`Money.ROUNDING`,
the single place the rule is written). Inside the amortization engine:
- the EMI is computed with high-precision `BigDecimal` and rounded **once**;
- each month's interest is `balance x bps / 120,000`, also rounded **once** (no pre-rounded
  monthly rate);
- the **last installment repays whatever principal is left**, so the principal of all
  installments adds up exactly to the loan amount.

Half up was chosen over truncation because it is unbiased on average and is what a borrower
expects on a statement; truncation would always favour one side by a fraction of a unit.

## Consequences
- Schedules always sum exactly; the last installment can differ from the others by a few minor
  units. That is deliberate and tested.
- Anything that needs a different rounding rule changes `Money.ROUNDING`, nothing else.
- Cost: callers must convert between display amounts and minor units at the screen boundary.
