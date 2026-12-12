# EMI-Loan-Tracker

A loan and EMI tracker in Java (Maven, Spring Boot), built for *Software Design and Architecture*.
It looks simple but handles the parts of lending that are easy to get wrong: **money precision, a
loan lifecycle state machine, late fees, and idempotent payments**.

## Status

The domain layer, persistence (users, loans, schedules, ledger), the application layer, the daily
scan and a basic Thymeleaf UI are built. Missing: login, a loan-creation page, floating-rate loans
in the application service.

| Area | State |
|---|---|
| `Money` (whole minor units, explicit rounding, no floats) | Done, tested |
| `Loan` model, `LoanFactory`, `LoanBuilder` | Done, tested |
| Loan lifecycle: State pattern + `ScheduleLoanContext` | Done, tested |
| Rate lookup: `RateStrategy` (fixed, floating) | Done, tested; used by the engine |
| Amortization engine: EMI, month-end dates, last installment absorbs remainder, regeneration after prepayment or rate change | Done, tested; see known gaps |
| Ledger: `LedgerRepository`, `PostgresLedgerRepository`, SQL schema | Done; integration test needs a running PostgreSQL |
| Late fees: `FlatLateFeePolicy`, `DailyAccruingLateFeePolicy`, `FeeAccrualService` | Done, tested |
| Payments: allocation, idempotent `PaymentService`, webhook (signature + freshness) | Done, tested |
| Payment gateway: `VendorGatewayAdapter` + `ResilientPaymentGateway` (retry, circuit breaker) | Done, tested |
| Events, `NotificationDispatcher`, `AuditLogger` | Done, tested |
| Daily due-date scan: `DueDateScanner` + `ScheduledScan` | Done, tested |
| Application layer: `LoanApplicationService`, `LoanPosition`, `LedgerDuesProvider`, JDBC repositories | Done, tested |
| Webhook endpoint and payment pages (`web/`) | Done; cross-layer test in `WebhookWithApplicationLayerTest` |
| Web UI (Thymeleaf): loans, dashboard, loan page, pay form, schedule, history, notifications, audit | Basic version done; no login or loan-creation page |

### Known gaps
- Payment splits are carried by events, not stored in the ledger; events are in-process and not
  durable (ADR 0003, 0004).
- `mvn test` needs a PostgreSQL at `localhost:5432` for the one integration test.

## Architecture

Layered architecture with event-driven side effects. The domain is plain Java with no framework
code; Spring and PostgreSQL sit at the edge. Money is stored as `long` minor units. See
[`docs/architecture-decision.md`](docs/architecture-decision.md) and the C4 diagrams in
[`docs/c4-architecture.md`](docs/c4-architecture.md).

## Design patterns

| Pattern | Where | Purpose |
|---|---|---|
| State | `domain/loan/state` | Loan lifecycle without `switch` chains |
| Strategy | `domain/rate`, `domain/fee` | Pluggable rate lookup and late-fee rules |
| Observer | `domain/event`, `notification`, `audit` | Notifications and auditing react to events |
| Factory Method (simple factory) | `LoanFactory` | Creates fixed- and floating-rate loans |
| Builder | `LoanBuilder` | Assembles a `Loan` from its many fields |
| Adapter | `VendorGatewayAdapter` | Isolates the payment provider |
| Decorator | `ResilientPaymentGateway` | Adds retry and a circuit breaker to any gateway |
| Repository | `LedgerRepository` | Hides storage from the domain |

What each one is, why it was chosen and how it works: [`docs/design-patterns.md`](docs/design-patterns.md).
SOLID mapping and one documented refactor: [`docs/solid-design.md`](docs/solid-design.md).
Decisions and trade-offs: [`docs/adr/`](docs/adr) and the architecture decision.
Course report: [`reports/README.md`](reports/README.md).

## Project layout

```
src/main/java/com/emitracker
├── domain
│   ├── Loan, LoanBuilder, LoanFactory, Money, enums
│   ├── loan/state     State pattern; ScheduleLoanContext drives it
│   ├── rate           Strategy: fixed, floating
│   ├── schedule       Schedule, Installment, AmortizationEngine
│   ├── fee            Late-fee policies, FeeAccrualService
│   ├── payment        Allocator, PaymentService; gateway/ and webhook/
│   ├── ledger         LedgerEntry, LedgerRepository, LedgerWriter
│   ├── event          Events, EventBus
│   ├── notification   NotificationDispatcher, senders
│   └── audit          AuditLogger, AuditLog
└── infrastructure/persistence   PostgresLedgerRepository
```

## Build and test

Requires Java 21 and Maven. The domain tests need nothing else.

```
mvn test
```

The integration test `PostgresLedgerRepositoryTest` needs PostgreSQL at `localhost:5432`
(database `emitracker`, user `admin`) with the table from `docs/ledger_schema.sql`.

## Roadmap
1. Login (replaces `DemoUser`) and a loan-creation page
2. Floating-rate loans in `LoanApplicationService`
3. Outbox for durable events
