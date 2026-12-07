# Project Report: EMI Loan Tracker

**Course:** Software Design and Architecture, Atlas University
**Team:** Rania (Person B: payments and operations) and Irem (Person A: domain, ledger, engine)
**Repository:** github.com/IR-Projects/EMI-Loan-Tracker

> This report follows the Sprint B checklist (all module checklists applied, final C4-style diagram,
> at least one ADR on a real trade-off, code and report on `main`). If the course provides its own
> report template, move these sections into it; the content is complete.

---

## 1. The problem and why it is a good architecture exercise

A loan tracker looks like CRUD, but it hides problems where a small mistake costs real money:

| Problem | Why it is hard | Where we solved it |
|---|---|---|
| Money precision | Floats lose cents; rounding must be explicit and consistent | `Money` (whole minor units, `long`) |
| Schedules | EMI formula, month-end dates, rounding remainder | `AmortizationEngine` |
| Loan lifecycle | Rules differ per stage and must be idempotent | State pattern, `ScheduleLoanContext` |
| Late fees | Grace period, flat vs growing fees, never charge twice | `LateFeePolicy`, `FeeAccrualService` |
| Payments | Same payment can arrive twice; partial payments; forged webhooks | `PaymentService`, `WebhookHandler` |
| Provider failures | Timeouts and outages must not cause double charges or cascades | `ResilientPaymentGateway` |
| Traceability | Every balance change must be explainable | Append-only ledger, events, audit log |

## 2. Architecture

**Style:** layered architecture with event-driven side effects, a pure-Java domain and
PostgreSQL behind a repository. Full reasoning and rejected alternatives (including microservices)
are in [`docs/architecture-decision.md`](../docs/architecture-decision.md).

**C4 diagrams:** context, containers and domain components in
[`docs/c4-architecture.md`](../docs/c4-architecture.md).

**Why not microservices:** one two-person team, one deployable, shared data. Services would add
contracts, deployment and failure modes with no benefit at this size. The seams that would let us
split later already exist: `EventBus` could become a broker, `LedgerRepository` could become a service.

## 3. Module checklist

| Module | What we applied | Evidence |
|---|---|---|
| M1 Introduction | Quality goals: correctness, auditability, resilience, testability | Section 7 |
| M2 OO design principles | One documented refactor; SOLID mapped onto the code, with gaps stated | [`docs/solid-design.md`](../docs/solid-design.md) |
| M3 Creational and structural patterns | Factory Method (simple factory), Builder, Adapter, Decorator | [`docs/design-patterns.md`](../docs/design-patterns.md) |
| M4 Behavioral patterns | State, Strategy (rates and fees), Observer | same |
| M5 Architectural styles | Layered + event-driven chosen and justified | architecture decision |
| M6 Domain-driven design | Bounded contexts and shared language, below | Section 4 |
| M7 Microservices | Considered and rejected with reasons; extraction seams identified | Section 2 |
| M8 Distributed systems and resilience | Idempotency, retry, circuit breaker, webhook replay defence | Section 5 |
| M9 Documentation and ADRs | Three ADRs plus the architecture decision; C4 diagrams | [`docs/adr/`](../docs/adr) |
| M10 Quality attributes and evaluation | Test results and fault-injection checks | Section 7 |

## 4. Domain-driven design

**Ubiquitous language** (the same words in code, tests and docs): loan, installment, schedule,
grace period, overdue, delinquent, due, dues (fees, interest, principal), allocation, ledger entry,
idempotency key, accrual.

**Bounded contexts**, each a package with its own model:
- **Lending core** (`Loan`, `Schedule`, `Installment`, `AmortizationEngine`, state classes):
  what a loan is and what state it is in.
- **Fees and payments** (`fee`, `payment`): what is owed and what was paid.
- **Ledger** (`ledger`): the append-only record of balance changes; the source of truth.
- **Reactions** (`notification`, `audit`): react to events and own nothing the others depend on.

Contexts talk through the ledger and through immutable events, never by reaching into each
other's objects. Value objects (`Money`, `Installment`, `Allocation`) are immutable and validate
themselves.

## 5. Resilience and distributed-systems concerns

- **Idempotency** (ADR 0002): every payment and every fee entry carries a key. A repeated request
  writes nothing and announces nothing; the same key with a different amount is a conflict.
- **Webhook defence:** HMAC-SHA256 signature compared in constant time, a freshness window against
  replays, and the provider's event id as the idempotency key.
- **Retry and circuit breaker:** temporary failures are retried with growing pauses, rejections are
  not; repeated failures open the circuit so the provider is left alone, and a single trial call
  decides when to close it. The same key is sent on every retry.
- **Failure isolation:** a failing notification sender is recorded and skipped; it cannot undo a
  payment already in the ledger.

## 6. Decisions and trade-offs (ADRs)

| ADR | Decision | Main trade-off accepted |
|---|---|---|
| Architecture decision | Layered + event-driven, PostgreSQL ledger, Thymeleaf UI | Less interactive UI than a SPA |
| 0002 | Idempotency via the ledger key, checked in code and enforced by the database | One extra read per payment |
| 0003 | In-process event bus behind an interface | Events not durable across a crash (outbox is future work) |
| 0004 | Allocate fees, then interest, then principal; one ledger entry per payment | The split is not rebuildable from the ledger alone |

## 7. Quality attributes and evaluation

| Quality | How we achieved it | How we checked it |
|---|---|---|
| Correctness (money) | Integer minor units, explicit rounding, last installment absorbs remainder | `MoneyTest`; engine output compared with an independent EMI calculation (principal sums exactly) |
| Idempotency | Layered checks, unique key | Tests for duplicate, conflicting and racing requests |
| Resilience | Retry, circuit breaker | State-machine tests with scripted failures and a controllable clock |
| Security | Signed, fresh webhooks | Tests for forged, tampered, stale and future-dated messages |
| Testability | Pure domain, interfaces at every edge, in-memory test doubles | 180 unit tests run without any database |
| Auditability | Append-only ledger, event-driven audit log | End-to-end test follows one loan from creation to payment |

**Fault injection:** we deliberately broke five behaviours one at a time (payment allocation order,
duplicate detection, webhook signature check, circuit opening, fee accrual) and confirmed the test
suite fails for each. Removing only the first of the two duplicate-protection layers changed
nothing, which is expected because the second layer takes over; removing both failed six tests.

**Results:** 180 domain tests pass. The one Spring integration test needs a running PostgreSQL and
was not run in the automated environment.

## 8. Limitations and future work

- `AmortizationEngine` does not yet use `RateStrategy` or `dueDayOfMonth`: floating-rate loans
  currently generate zero interest, and due dates follow the start date.
- The daily due-date scheduler, the real `DuesProvider` and the Thymeleaf UI are not built.
- Events are in-process; an outbox table would make notifications and audit durable.
- Payment splits live in events, not in the ledger.

## 9. How to run

Java 21 and Maven. `mvn test` runs the domain tests; the PostgreSQL integration test also needs a
database (see the main README).
