package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.IntegrationTest;
import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.RejectionReason;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.model.TransactionResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.abdimaalik.portfolio.model.Transaction.Type.BUY;
import static com.abdimaalik.portfolio.model.Transaction.Type.SELL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdempotencyTest extends IntegrationTest {

    @BeforeEach
    void addAssets() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));
        portfolio.addAsset(new Asset("BTC", BigDecimal.valueOf(1000), 0.8));
    }

    @Test
    void sameKeyAndRequestReturnsTheOriginalResult() {
        TransactionResult first = submit("k1", BUY, "AAPL", "500");
        submit("k2", BUY, "AAPL", "1");
        TransactionResult retry = submit("k1", BUY, "AAPL", "500.00");

        assertFalse(first.replayed());
        assertTrue(retry.replayed());
        assertEquals(first.entry(), retry.entry());
        assertMoney("1501", valueOf("AAPL"));
        assertEquals(List.of(AuditEntry.Status.APPLIED, AuditEntry.Status.APPLIED, AuditEntry.Status.REPLAYED),
                auditLog().stream().map(AuditEntry::status).toList());
    }

    @ParameterizedTest
    @CsvSource({"BUY, AAPL, 501", "SELL, AAPL, 500", "BUY, BTC, 500"})
    void sameKeyWithADifferentRequestIsRejected(Transaction.Type type, String asset, String amount) {
        TransactionResult original = submit("k1", BUY, "AAPL", "500");

        TransactionResult conflict = submit("k1", type, asset, amount);

        assertEquals(RejectionReason.Code.IDEMPOTENCY_KEY_CONFLICT, onlyReason(conflict));
        assertMoney("1500", valueOf("AAPL"));
        assertMoney("1000", valueOf("BTC"));
        // The key still belongs to the original request.
        assertEquals(original.entry(), submit("k1", BUY, "AAPL", "500").entry());
    }

    @Test
    void rejectionIsAlsoReplayedEvenIfItWouldNowSucceed() {
        TransactionResult rejected = submit("k1", SELL, "AAPL", "1200");
        submit("k2", BUY, "AAPL", "500");

        TransactionResult retry = submit("k1", SELL, "AAPL", "1200");

        assertEquals(RejectionReason.Code.INSUFFICIENT_ASSET_VALUE, onlyReason(retry));
        assertEquals(rejected.entry(), retry.entry());
        assertMoney("1500", valueOf("AAPL"));
    }

    @Test
    void invalidAmountDoesNotUseUpTheKey() {
        assertEquals(RejectionReason.Code.INVALID_AMOUNT, onlyReason(submit("k1", BUY, "AAPL", "0.00001")));

        assertEquals(AuditEntry.Status.APPLIED, submit("k1", BUY, "AAPL", "1").entry().status());
    }

    @RepeatedTest(10)
    void racingCopiesAreAppliedOnceAndAllSeeTheSameResult() throws Exception {
        List<TransactionResult> results = race(16, i -> new Transaction("k1", BUY, "AAPL", BigDecimal.valueOf(500)));

        assertMoney("1500", valueOf("AAPL"));
        assertEquals(1, results.stream().filter(result -> !result.replayed()).count());
        assertEquals(1, results.stream().map(TransactionResult::entry).distinct().count());
    }

    /** The two requests lock different asset rows, so only the key itself can stop the second one. */
    @RepeatedTest(10)
    void racingRequestsForDifferentAssetsCannotShareAKey() throws Exception {
        List<TransactionResult> results = race(16,
                i -> new Transaction("k1", BUY, i % 2 == 0 ? "AAPL" : "BTC", BigDecimal.valueOf(500)));

        assertMoney("2500", portfolio.getTotalValue());
        assertEquals(1, results.stream().filter(result -> result.entry().status() == AuditEntry.Status.APPLIED
                && !result.replayed()).count());
        assertEquals(8, results.stream().filter(result -> !result.entry().reasons().isEmpty()
                && onlyReason(result) == RejectionReason.Code.IDEMPOTENCY_KEY_CONFLICT).count());
    }

    private interface Request {
        Transaction number(int i);
    }

    private List<TransactionResult> race(int threads, Request request) throws Exception {
        List<Callable<TransactionResult>> calls = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Transaction tx = request.number(i);
            calls.add(() -> portfolio.applyTransaction(tx));
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<TransactionResult> results = new ArrayList<>();
            for (Future<TransactionResult> future : pool.invokeAll(calls)) {
                results.add(future.get());
            }
            return results;
        }
    }

    private TransactionResult submit(String key, Transaction.Type type, String asset, String amount) {
        return portfolio.applyTransaction(new Transaction(key, type, asset, new BigDecimal(amount)));
    }

    private static RejectionReason.Code onlyReason(TransactionResult result) {
        assertEquals(1, result.entry().reasons().size());
        return result.entry().reasons().get(0).code();
    }
}
