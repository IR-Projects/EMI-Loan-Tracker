# ADR 0004: Allocate payments fees, then interest, then principal; one ledger entry per payment

**Status:** Accepted
**Date:** 2026-12-07

## Context
A payment may be smaller than what is due. We must decide what it clears first, and how to store it.

## Decision
- **Order: late fees, then interest, then principal.** A partial payment never reduces principal
  while fees or interest are unpaid, so interest keeps being calculated on the true balance and
  borrowers cannot dodge fees by paying "principal only". Any amount beyond what is due is
  reported as `excess` (a possible prepayment) and never discarded.
- **One `PAYMENT` ledger entry for the full amount**, with the split carried by the
  `PaymentRecorded` event, instead of one ledger entry per component.

## Alternatives rejected
- *Principal first:* lowers interest sooner, but lets fees accumulate unpaid and is the opposite of
  common lending practice.
- *One ledger entry per component:* the split would live in the ledger itself, which is better for
  reporting, but needs new entry types (for example `PAYMENT_FEE`) and derived idempotency keys.

## Consequences
- Simple and matches the existing ledger schema.
- Weakness: the split cannot be rebuilt from the ledger alone later, only from events or by
  recomputing. If reporting by component becomes important, move to per-component entries.
