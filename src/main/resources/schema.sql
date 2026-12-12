-- Runs at every start (spring.sql.init.mode=always), so every statement must be safe to repeat.

CREATE TABLE IF NOT EXISTS users (
    id            UUID PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,
    name          VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL
);

CREATE TABLE IF NOT EXISTS loans (
    id                UUID PRIMARY KEY,
    user_id           UUID NOT NULL REFERENCES users(id),
    name              VARCHAR(255) NOT NULL,
    description       TEXT,
    principal_minor   BIGINT NOT NULL,
    currency          VARCHAR(3) NOT NULL,
    interest_rate_bps INTEGER NOT NULL,
    tenure_months     INTEGER NOT NULL,
    due_day_of_month  INTEGER NOT NULL,
    grace_period_days INTEGER NOT NULL,
    start_date        DATE NOT NULL,
    lender_name       VARCHAR(255) NOT NULL,
    rate_type         VARCHAR(20) NOT NULL,
    status            VARCHAR(20) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_loans_user_id ON loans(user_id);

CREATE TABLE IF NOT EXISTS schedule_items (
    loan_id             UUID NOT NULL REFERENCES loans(id) ON DELETE CASCADE,
    installment_no      INTEGER NOT NULL,
    due_date            DATE NOT NULL,
    principal_minor     BIGINT NOT NULL,
    interest_minor      BIGINT NOT NULL,
    balance_after_minor BIGINT NOT NULL,
    currency            VARCHAR(3) NOT NULL,
    PRIMARY KEY (loan_id, installment_no)
);
CREATE INDEX IF NOT EXISTS idx_schedule_items_due_date ON schedule_items(due_date);

-- Append-only ledger. No foreign key to loans on purpose: deleting a loan keeps its history.
CREATE TABLE IF NOT EXISTS ledger_entries (
    id              UUID PRIMARY KEY,
    loan_id         UUID NOT NULL,
    entry_type      VARCHAR(50) NOT NULL,
    amount_minor    BIGINT NOT NULL,
    currency        VARCHAR(3) NOT NULL,
    timestamp       TIMESTAMP NOT NULL,
    idempotency_key VARCHAR(255) UNIQUE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_ledger_loan_id ON ledger_entries(loan_id);
