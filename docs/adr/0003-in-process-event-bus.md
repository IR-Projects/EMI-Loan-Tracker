# ADR 0003: Start with an in-process event bus

**Status:** Accepted
**Date:** 2026-12-07

## Context
Notifications and the audit log must react to payments, fees and state changes, but the code that
causes those things should not know who is listening. The architecture decision already chose an
event-driven style. We must decide how events travel.

## Options considered
1. **Message broker (Kafka, RabbitMQ).** Durable and scalable, but needs infrastructure the
   course project does not have and adds failure modes (broker down, ordering, retries).
2. **In-process synchronous bus.** Trivial to run and test, events arrive in order, no new
   infrastructure. Events are lost if the process dies mid-delivery, and everything runs in one
   process.
3. **Direct calls** (payment code calls the notifier). Simplest, but couples every producer to
   every consumer.

## Decision
Option 2 behind an `EventBus` interface (`InMemoryEventBus`). Producers depend on
`EventPublisher`, consumers subscribe through `EventBus`, so a broker-backed implementation can
replace it without touching either side.
Delivery is isolated: a subscriber that throws is recorded and skipped, so a broken SMS sender
can never undo a payment that was already written to the ledger.

## Consequences
- Easy to test and reason about; one end-to-end test covers a whole loan lifecycle.
- **Durability gap:** the ledger is the source of truth and is durable; notifications and audit
  records derived from events are not, if the process crashes between the ledger write and the
  event. Closing it would need an outbox table written in the same transaction as the ledger entry.
  This is recorded as known future work, not hidden.
