package com.emitracker.domain.ledger;

import java.util.Objects;
import java.util.Optional;

/**
 * Appends a ledger entry at most once per idempotency key.
 *
 * <p>The database's unique constraint on the key is the real guarantee. This class adds two
 * things on top without needing any framework: a check before writing (so the normal repeat
 * case never even reaches the database), and a re-check when the write fails (so two requests
 * racing with the same key end up with one entry and one "already there", not an error).
 */
public final class LedgerWriter {

    private LedgerWriter() {
    }

    /**
     * @return empty if {@code entry} was written; otherwise the entry that already held its key
     * @throws RuntimeException the repository's own failure, if the write failed and no entry
     *         with that key exists (so the failure was not a duplicate)
     */
    public static Optional<LedgerEntry> appendIfAbsent(LedgerRepository repository, LedgerEntry entry) {
        Objects.requireNonNull(repository, "repository must not be null");
        Objects.requireNonNull(entry, "entry must not be null");

        Optional<LedgerEntry> existing = findByKey(repository, entry);
        if (existing.isPresent()) {
            return existing;
        }
        try {
            repository.append(entry);
            return Optional.empty();
        } catch (RuntimeException e) {
            Optional<LedgerEntry> raced = findByKey(repository, entry);
            if (raced.isPresent()) {
                return raced;
            }
            throw e;
        }
    }

    private static Optional<LedgerEntry> findByKey(LedgerRepository repository, LedgerEntry entry) {
        return repository.findByLoanId(entry.loanId()).stream()
                .filter(e -> e.idempotencyKey().equals(entry.idempotencyKey()))
                .findFirst();
    }
}
