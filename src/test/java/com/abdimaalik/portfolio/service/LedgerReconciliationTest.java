package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.IntegrationTest;
import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.AuditEntry.EventType;
import com.abdimaalik.portfolio.model.AuditEntry.Status;
import com.abdimaalik.portfolio.model.RejectionReason;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.model.TransactionResult;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs buys, sells, market updates and shared idempotency keys at the same time
 * across several assets, then rebuilds every balance from the audit log.
 *
 * <p>Market updates multiply, so the final value depends on the order of events
 * and cannot be found by adding up trades. Each asset's entries are therefore
 * replayed in version order and must explain its value exactly.
 */
class LedgerReconciliationTest extends IntegrationTest {

    private static final int THREADS = 16;
    private static final int KEYS = 600;
    private static final int MARKET_UPDATES = 40;
    private static final BigDecimal INITIAL_VALUE = new BigDecimal("1000.0001");
    private static final List<String> ASSETS = List.of("AAPL", "BOND", "BTC", "GOLD");

    @RepeatedTest(10)
    void everyBalanceIsExplainedByItsAuditTrail(RepetitionInfo repetition) throws Exception {
        for (String asset : ASSETS) {
            portfolio.addAsset(new Asset(asset, INITIAL_VALUE, 0.5));
        }
        Random random = new Random(repetition.getCurrentRepetition());

        // Two requests per key, next to each other so that they race.
        List<Callable<TransactionResult>> work = new ArrayList<>();
        int conflictingKeys = 0;
        for (int i = 0; i < KEYS; i++) {
            Transaction first = randomTrade("key-" + i, random);
            boolean conflicting = i % 10 == 0;
            Transaction second = conflicting ? sameKeyOtherAsset(first) : first;
            conflictingKeys += conflicting ? 1 : 0;
            work.add(() -> portfolio.applyTransaction(first));
            work.add(() -> portfolio.applyTransaction(second));
        }
        for (int i = 0; i < MARKET_UPDATES; i++) {
            long seed = random.nextLong();
            work.add(random.nextInt(work.size()), () -> {
                market.simulateFluctuations(new Random(seed));
                return null;
            });
        }

        Map<String, List<TransactionResult>> resultsByKey = run(work);
        List<AuditEntry> entries = auditLog();

        assertEachKeyWasDecidedOnce(resultsByKey, conflictingKeys);
        for (String asset : ASSETS) {
            assertTrailExplainsBalance(asset, entries);
        }
        assertEquals(2 * KEYS + MARKET_UPDATES * ASSETS.size(), entries.size(), "every event is audited");
        assertEquals(KEYS, countRows("idempotency_keys"));

        // The workload must have exercised everything it claims to.
        for (EventType type : List.of(EventType.BUY, EventType.SELL, EventType.MARKET_UPDATE)) {
            assertTrue(entries.stream().anyMatch(e -> e.eventType() == type && e.status() == Status.APPLIED));
        }
        assertTrue(entries.stream().flatMap(e -> e.reasons().stream())
                .anyMatch(r -> r.code() == RejectionReason.Code.INSUFFICIENT_ASSET_VALUE));
    }

    private void assertTrailExplainsBalance(String asset, List<AuditEntry> entries) {
        List<AuditEntry> trail = entries.stream()
                .filter(e -> asset.equals(e.assetName()) && e.status() == Status.APPLIED)
                .sorted(Comparator.comparing(AuditEntry::assetVersion)).toList();

        BigDecimal value = INITIAL_VALUE;
        long version = 0;
        for (AuditEntry entry : trail) {
            assertEquals(++version, entry.assetVersion(), "gap or repeat in versions of " + asset);
            assertEquals(value, entry.valueBefore(), "broken chain at " + entry);
            // Calculated here on purpose, instead of calling the code under test.
            value = switch (entry.eventType()) {
                case BUY -> value.add(entry.amount());
                case SELL -> value.subtract(entry.amount());
                case MARKET_UPDATE -> value.multiply(entry.rate()).setScale(4, RoundingMode.HALF_EVEN);
                case LEGACY -> throw new AssertionError("unexpected " + entry);
            };
            assertEquals(value, entry.valueAfter(), "wrong result at " + entry);
            assertTrue(value.signum() >= 0, "negative at " + entry);
        }

        Asset stored = portfolio.findAsset(asset).orElseThrow();
        assertEquals(value, stored.getValue(), asset + " does not match its audit trail");
        assertEquals(version, stored.getVersion());
    }

    private static void assertEachKeyWasDecidedOnce(Map<String, List<TransactionResult>> resultsByKey,
                                                    int conflictingKeys) {
        int conflicts = 0;
        for (List<TransactionResult> results : resultsByKey.values()) {
            assertEquals(2, results.size());
            List<TransactionResult> refused = results.stream().filter(LedgerReconciliationTest::isConflict).toList();
            conflicts += refused.size();
            if (refused.isEmpty()) {
                assertEquals(1, results.stream().filter(TransactionResult::replayed).count());
                assertEquals(results.get(0).entry(), results.get(1).entry(), "both callers see one result");
            } else {
                assertEquals(1, refused.size());
            }
        }
        assertEquals(KEYS, resultsByKey.size());
        assertEquals(conflictingKeys, conflicts);
    }

    private static boolean isConflict(TransactionResult result) {
        return result.entry().reasons().stream()
                .anyMatch(reason -> reason.code() == RejectionReason.Code.IDEMPOTENCY_KEY_CONFLICT);
    }

    /** Any exception, such as a deadlock, fails the test here. */
    private static Map<String, List<TransactionResult>> run(List<Callable<TransactionResult>> work) throws Exception {
        Map<String, List<TransactionResult>> resultsByKey = new HashMap<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            for (Future<TransactionResult> future : pool.invokeAll(work)) {
                TransactionResult result = future.get();
                if (result != null) {
                    resultsByKey.computeIfAbsent(result.entry().idempotencyKey(), key -> new ArrayList<>()).add(result);
                }
            }
        }
        return resultsByKey;
    }

    private static Transaction randomTrade(String key, Random random) {
        Transaction.Type type = random.nextBoolean() ? Transaction.Type.BUY : Transaction.Type.SELL;
        // Sells are larger on average, so balances run low and some are refused.
        int limit = type == Transaction.Type.BUY ? 2_000_000 : 3_000_000;
        return new Transaction(key, type, ASSETS.get(random.nextInt(ASSETS.size())),
                BigDecimal.valueOf(1 + random.nextInt(limit), 4));
    }

    private static Transaction sameKeyOtherAsset(Transaction tx) {
        String other = ASSETS.get((ASSETS.indexOf(tx.assetName()) + 1) % ASSETS.size());
        return new Transaction(tx.idempotencyKey(), tx.type(), other, tx.amount());
    }
}
