package com.emitracker.domain.ledger;

import com.emitracker.domain.Money;

import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class LedgerWriterTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private final UUID loanId = UUID.randomUUID();

    private LedgerEntry entry(String key, long amount) {
        return new LedgerEntry(UUID.randomUUID(), loanId, LedgerEntryType.PAYMENT,
                Money.ofMinor(amount, TRY), LocalDateTime.of(2026, 3, 1, 10, 0), key);
    }

    @Test
    void newKey_isWritten() {
        InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();

        Optional<LedgerEntry> existing = LedgerWriter.appendIfAbsent(ledger, entry("k1", 100));

        assertTrue(existing.isEmpty());
        assertEquals(1, ledger.size());
    }

    @Test
    void repeatedKey_isNotWrittenTwice_andReturnsTheOriginal() {
        InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();
        LedgerEntry first = entry("k1", 100);
        LedgerWriter.appendIfAbsent(ledger, first);

        Optional<LedgerEntry> existing = LedgerWriter.appendIfAbsent(ledger, entry("k1", 100));

        assertSame(first, existing.orElseThrow());
        assertEquals(1, ledger.size());
    }

    @Test
    void raceLostAtTheDatabase_isTreatedAsAlreadyThere() {
        LedgerEntry winner = entry("k1", 100);
        // Looks empty on the first check, then another request wins the insert before ours.
        InMemoryLedgerRepository racing = new InMemoryLedgerRepository() {
            private boolean firstLookup = true;

            @Override
            public synchronized List<LedgerEntry> findByLoanId(UUID id) {
                if (firstLookup) {
                    firstLookup = false;
                    return List.of();
                }
                return super.findByLoanId(id);
            }
        };
        racing.append(winner);

        Optional<LedgerEntry> existing = LedgerWriter.appendIfAbsent(racing, entry("k1", 100));

        assertSame(winner, existing.orElseThrow());
        assertEquals(1, racing.size());
    }

    @Test
    void unrelatedRepositoryFailure_isNotSwallowed() {
        LedgerRepository broken = new LedgerRepository() {
            @Override
            public void append(LedgerEntry e) {
                throw new IllegalStateException("database down");
            }

            @Override
            public List<LedgerEntry> findByLoanId(UUID id) {
                return List.of();
            }
        };

        assertThrows(IllegalStateException.class, () -> LedgerWriter.appendIfAbsent(broken, entry("k1", 100)));
    }
}
