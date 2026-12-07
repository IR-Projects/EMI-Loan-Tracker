# ADR 0002: Make payments idempotent through the ledger's idempotency key

**Status:** Accepted
**Date:** 2026-12-07

## Context
Payment providers deliver webhooks at least once, networks drop replies, and users double-click.
The same payment can therefore reach us several times. Recording it twice would credit the
borrower twice, which is the worst bug a loan system can have.

## Options considered
1. **Check in application code only** (read, then write). Simple, but two requests arriving at
   the same moment can both pass the check and both write.
2. **Database unique constraint only.** Safe, but the failure surfaces as a framework-specific
   exception, the domain cannot tell "duplicate" from "database down", and a repeated request
   becomes an error instead of a normal answer.
3. **Both, layered.** Check first (normal case never errors), rely on the unique constraint as
   the real guarantee, and when a write fails, re-check: if the key now exists we lost a race and
   it is a duplicate; if not, it was a real failure and is rethrown.

## Decision
Option 3, implemented in `LedgerWriter.appendIfAbsent`, used by both `PaymentService` and
`FeeAccrualService`. Payments use the caller's key (webhooks use `webhook:<eventId>`); fee
entries use `fee:<loan>:<installment>:<date>`.
The same key with a **different amount** raises `IdempotencyConflictException` instead of being
treated as a repeat, because accepting it would silently hide a changed or lost payment.

## Consequences
- A retried payment returns `DUPLICATE` and writes and announces nothing.
- The domain stays free of Spring exceptions; the guarantee still comes from PostgreSQL.
- Cost: one extra read per payment (the loan's ledger entries are listed to find the key). Fine
  at this scale; a `findByIdempotencyKey` query would remove it if loans accumulate many entries.
