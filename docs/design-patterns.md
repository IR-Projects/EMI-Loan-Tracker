# Design Patterns: what, where, why and how

Every pattern below exists in the code and has tests. For each: **what** it is, **where** to find
it, **why** we used it here (the problem it solved), **how** it works, and the **trade-off**.
The one-line "say it" is for presenting.

| Pattern | Kind | Main classes |
|---|---|---|
| State | Behavioral | `LoanState`, `ActiveState`, `DueState`, `OverdueState`, `DelinquentState`, `ClosedState` |
| Strategy | Behavioral | `RateStrategy` (fixed, floating); `LateFeePolicy` (flat, daily accruing) |
| Observer | Behavioral | `EventBus` / `InMemoryEventBus`, `NotificationDispatcher`, `AuditLogger` |
| Factory Method (simple factory) | Creational | `LoanFactory` |
| Builder | Creational | `LoanBuilder` via `Loan.builder()` |
| Adapter | Structural | `VendorGatewayAdapter` over `VendorGatewayClient` |
| Decorator | Structural | `ResilientPaymentGateway` around any `PaymentGateway` |
| Repository | Architectural | `LedgerRepository` and `PostgresLedgerRepository` |
| Value Object | Domain | `Money`, `Installment`, `Allocation`, events (all immutable records) |

---

## State: the loan lifecycle
- **What:** each stage of a loan is its own class. The class decides what each event does and
  returns the next state.
- **Where:** `domain/loan/state`. Driven by `ScheduleLoanContext`.
- **Why:** a loan moves Active, Due, Overdue, Delinquent, Closed, and the rules differ per stage
  (for example a payment while Overdue may return the loan to Active or Due, while Closed ignores
  everything). One class with a `switch` on status would grow with every rule and be hard to test.
- **How:** `LoanState` has one method per event (`onDueDateReached`, `onGraceExpired`,
  `onDelinquencyThresholdReached`, `onPaymentApplied`). Each state asks a `LoanContext` for facts
  ("is anything overdue?") and returns the resulting state. `ScheduleLoanContext` answers those
  questions from the schedule and today's date, and fires the events in a fixed order so a loan not
  looked at for weeks still lands in the right state.
- **Trade-off:** adding a state means a new class and editing the states that should move into it.
  More files than a `switch`, but each is tiny and tested alone against a fake context.
- **Say it:** "Each loan stage is an object that knows its own transitions, so rules do not pile up
  in one giant `switch`."

## Strategy: rates and late fees
- **What:** a family of interchangeable algorithms behind one interface.
- **Where:** `domain/rate` and `domain/fee`.
- **Why:** fixed vs floating rates differ only in how a rate is looked up; flat vs daily-accruing
  late fees differ only in how a fee is calculated. Everything else around them is the same.
- **How:** `LateFeePolicy.totalFee(overdueAmount, daysPastGrace)` returns the total owed so far.
  `FlatLateFeePolicy` charges a fixed amount once; `DailyAccruingLateFeePolicy` charges
  `overdue x dailyRate x days`, with an optional cap. `FeeAccrualService` takes any policy.
- **Design detail worth saying:** the policy returns the *total*, not the increment. The service
  subtracts what the ledger already holds, so running the daily scan twice cannot charge twice.
- **Trade-off:** one more interface to understand; in return a new fee rule is a new class and
  nothing existing changes.
- **Say it:** "The fee rule is pluggable, so a new rule is a new class, not a change to working code."

## Observer: events, notifications, audit
- **What:** producers announce what happened; listeners subscribe and react. Neither knows the other.
- **Where:** `domain/event`, `domain/notification`, `domain/audit`.
- **Why:** a payment should not have to know that an SMS and an audit record follow. Direct calls
  would couple every producer to every consumer.
- **How:** `PaymentService`, `FeeAccrualService` and `ScheduleLoanContext` publish
  `PaymentRecorded`, `LateFeeAccrued` and `LoanStateChanged` to an `EventPublisher`.
  `NotificationDispatcher` subscribes to the ones that need a message; `AuditLogger` subscribes to
  *all* events, so new event types are audited automatically. A subscriber that throws is
  recorded and skipped, so a broken notification sender cannot undo a payment.
- **Trade-off:** control flow is less visible than a direct call. The bus is in-process (ADR 0003),
  so events are not durable across a crash.
- **Say it:** "Business code announces facts; notifications and auditing listen. Adding a new
  reaction never touches the payment code."

## Factory Method (simple factory): creating loans
- **What:** named creation methods that decide *what kind* of object to build.
- **Where:** `LoanFactory.createFixedRateLoan` and `createFloatingRateLoan`.
- **Why:** callers should say "a fixed-rate loan" and not know which rate type or starting status
  to set.
- **Honest note:** strictly, the textbook Factory Method lets subclasses choose the product. This is
  a simple factory with named methods. If asked, say so.
- **Say it:** "The factory decides what kind of loan to create."

## Builder: assembling a loan
- **What:** builds a complex object step by step with named fields.
- **Where:** `LoanBuilder` through `Loan.builder()`; `LoanFactory` uses it.
- **Why:** `Loan` takes 13 constructor arguments, four of them adjacent `int`s
  (rate, tenure, due day, grace days). Swapping two compiles and may even look valid.
- **How:** `.principal(...)`, `.tenureMonths(...)` and so on, then `.build()`. The builder supplies
  defaults (random id, no description, zero grace days, status Active) and checks that rate,
  tenure and due day were set. Business rules stay in the `Loan` constructor, so there is one
  place where an invalid loan is rejected.
- **Say it:** "The factory chooses the kind of loan, the builder assembles it, and `Loan` validates it."

## Adapter: the payment provider
- **What:** makes one interface look like another.
- **Where:** `VendorGatewayAdapter` implements our `PaymentGateway` over a provider-shaped
  `VendorGatewayClient`.
- **Why:** providers speak in HTTP status codes and raw numbers; the rest of our code should speak
  in `Money` and two meaningful failures. Only the adapter knows the provider exists, so providers
  can be swapped and faked in tests.
- **How:** 2xx becomes a receipt; 408, 429 and 5xx (or the client throwing) become
  `GatewayUnavailableException` (retry may help); other 4xx become `GatewayRejectedException`
  (retry will not).
- **Say it:** "Our code never sees the provider's types. The adapter translates both ways."

## Decorator: retry and circuit breaker
- **What:** wraps an object to add behaviour without changing it, keeping the same interface.
- **Where:** `ResilientPaymentGateway` wraps any `PaymentGateway`.
- **Why:** providers fail temporarily. Retrying and backing off is generic and should not be
  copy-pasted into every gateway.
- **How:** temporary failures are retried with a growing pause; rejections never are. After
  several failures in a row the circuit *opens* and calls fail instantly, leaving the provider
  alone. After a cool-down one trial call is allowed: success closes the circuit, failure reopens it.
  The same idempotency key is sent on every retry, so a charge whose reply was lost is not charged
  twice.
- **Say it:** "Resilience is a wrapper, so any gateway gets it, and the gateway itself stays simple."

## Repository, Value Object
- **Repository:** `LedgerRepository` hides storage. The domain depends on the interface;
  `PostgresLedgerRepository` implements it, and tests use an in-memory version with the same
  unique-key rule.
- **Value Object:** `Money` stores whole minor units in a `long`, never floating point, and
  refuses to mix currencies. Records such as `Installment`, `Allocation` and the events are
  immutable and validate themselves.

---

## Two ideas that are not GoF patterns but matter
- **Idempotency:** the same payment arriving twice must not be applied twice. A check before the
  write, plus the database's unique constraint, plus a re-check if the write fails (ADR 0002).
- **Webhook defence:** a signature check (HMAC-SHA256, compared in constant time), a freshness
  window against replays, and the provider's event id as the idempotency key.

## Known gaps to be honest about
- `AmortizationEngine` ignores `RateStrategy` and `dueDayOfMonth`: floating-rate loans currently
  generate zero interest, and due dates follow the start date, not the chosen due day.
- Payment splits are carried by events, not stored in the ledger (ADR 0004).
- Events are in-process and not durable (ADR 0003).
- `Loan` still stores a plain `LoanStatus`; the lifecycle runs in `ScheduleLoanContext`.
- The Postgres integration test needs a running database, and the schema is not yet loaded
  automatically.
