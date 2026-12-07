# C4 Architecture Diagrams

Three levels of the C4 model for the EMI Loan Tracker. Solid boxes exist in the code today;
boxes marked *(planned)* are in the architecture decision but not built yet.

## Level 1: System context

Who uses the system and what it talks to.

```mermaid
flowchart TB
    borrower["Borrower<br/>(person with a loan)"]
    lender["Lender staff<br/>(views loans, fees, audit trail)"]
    system["EMI Loan Tracker<br/>Tracks loans, schedules, fees<br/>and payments"]
    gateway["Payment provider<br/>(external)<br/>Takes card payments, sends webhooks"]
    notify["Email / SMS provider<br/>(external, planned)"]
    db[("PostgreSQL<br/>append-only ledger")]

    borrower -->|"views loan, pays"| system
    lender -->|"reviews"| system
    system -->|"charges"| gateway
    gateway -->|"payment-succeeded webhook"| system
    system -->|"sends messages"| notify
    system -->|"reads and appends entries"| db
```

## Level 2: Containers

The deployable pieces. The domain is deliberately free of framework code; Spring and
PostgreSQL sit at the edge.

```mermaid
flowchart TB
    subgraph app["Spring Boot application"]
        web["Web UI (Thymeleaf)<br/>planned"]
        services["Application services<br/>planned"]
        domain["Domain<br/>pure Java, no framework<br/>loans, schedules, fees, payments, events"]
        infra["Infrastructure<br/>PostgresLedgerRepository"]
    end
    db[("PostgreSQL<br/>ledger_entries")]
    provider["Payment provider"]

    web --> services
    services --> domain
    infra -->|"implements LedgerRepository"| domain
    infra -->|"JDBC"| db
    provider -->|"signed webhook"| services
```

## Level 3: Components of the domain

What is inside the domain container, and who depends on whom.

```mermaid
flowchart LR
    subgraph lifecycle["Loan lifecycle"]
        loan["Loan / LoanFactory / LoanBuilder"]
        engine["AmortizationEngine"]
        schedule["Schedule / Installment"]
        ctx["ScheduleLoanContext"]
        states["LoanState + 5 states"]
        rate["RateStrategy<br/>(fixed, floating)"]
    end
    subgraph money["Fees and payments"]
        fees["FeeAccrualService<br/>LateFeePolicy (flat, daily)"]
        pay["PaymentService<br/>PaymentAllocator"]
        hook["WebhookHandler<br/>+ signature verifier"]
        gw["PaymentGateway<br/>Adapter + Resilient decorator"]
    end
    ledger[("LedgerRepository<br/>+ LedgerWriter")]
    bus{{"EventBus"}}
    notif["NotificationDispatcher"]
    audit["AuditLogger"]

    loan --> engine --> schedule
    rate -. "not wired in yet" .-> engine
    schedule --> ctx --> states
    ctx -->|"LoanStateChanged"| bus
    fees -->|"FEE_ACCRUAL"| ledger
    pay -->|"PAYMENT"| ledger
    fees -->|"LateFeeAccrued"| bus
    pay -->|"PaymentRecorded"| bus
    hook --> pay
    bus --> notif
    bus --> audit
```

The dotted line is honest about a gap: `AmortizationEngine` currently reads the loan's stored rate and
does not yet ask a `RateStrategy`, so floating-rate loans are not handled by the engine.

Reading guide: the lifecycle side decides *what state a loan is in*; the fees and payments side
decides *what is owed and what was paid* and writes it to the ledger; the event bus lets
notifications and the audit log react without the other code knowing they exist.
