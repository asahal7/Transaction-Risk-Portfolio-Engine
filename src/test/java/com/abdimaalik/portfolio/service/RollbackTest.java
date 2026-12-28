package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.IntegrationTest;
import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.model.TransactionResult;
import com.abdimaalik.portfolio.repository.AssetRepository;
import com.abdimaalik.portfolio.repository.AuditRepository;
import com.abdimaalik.portfolio.repository.IdempotencyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.stubbing.Stubber;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

/** Crashes a trade part way through, then retries it with the same key. */
class RollbackTest extends IntegrationTest {

    private static final Transaction BUY_500 =
            new Transaction("retry-me", Transaction.Type.BUY, "AAPL", BigDecimal.valueOf(500));

    @MockitoSpyBean
    private AssetRepository assets;
    @MockitoSpyBean
    private AuditRepository audit;
    @MockitoSpyBean
    private IdempotencyRepository idempotency;

    /** Each step runs after the ones above it have already written to the database. */
    enum Step { CHANGE_VALUE, WRITE_AUDIT, STORE_RESULT }

    @BeforeEach
    void addAsset() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));
    }

    @ParameterizedTest
    @EnumSource(Step.class)
    void crashLeavesNothingBehindAndARetryAppliesExactlyOnce(Step step) {
        failOnceAt(step, doThrow(new IllegalStateException("crash")).doCallRealMethod());

        assertThrows(IllegalStateException.class, () -> portfolio.applyTransaction(BUY_500));

        assertNothingWasSaved();
        assertRetryAppliesExactlyOnce();
    }

    @Test
    void lostDatabaseConnectionLeavesNothingBehindAndARetryAppliesExactlyOnce() {
        failOnceAt(Step.STORE_RESULT, doAnswer(invocation -> {
            // On this thread, JdbcTemplate uses the trade's own connection.
            new JdbcTemplate(dataSource).queryForList("SELECT pg_terminate_backend(pg_backend_pid())");
            return invocation.callRealMethod();
        }).doCallRealMethod());

        assertThrows(RuntimeException.class, () -> portfolio.applyTransaction(BUY_500));

        assertNothingWasSaved();
        assertRetryAppliesExactlyOnce();
    }

    @Test
    void retryAlreadyWaitingWhenTheFirstAttemptCrashesIsApplied() throws Exception {
        CountDownLatch firstHoldsTheKey = new CountDownLatch(1);
        failOnceAt(Step.STORE_RESULT, doAnswer(invocation -> {
            firstHoldsTheKey.countDown();
            waitUntilBlockedOnLock();
            throw new IllegalStateException("crash");
        }).doCallRealMethod());

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<TransactionResult> first = pool.submit(() -> portfolio.applyTransaction(BUY_500));
            firstHoldsTheKey.await();
            Future<TransactionResult> retry = pool.submit(() -> portfolio.applyTransaction(BUY_500));

            assertThrows(ExecutionException.class, first::get);
            assertFalse(retry.get().replayed());
        }

        assertMoney("1500", valueOf("AAPL"));
        assertEquals(1, countRows("audit_log"));
    }

    private void failOnceAt(Step step, Stubber failure) {
        switch (step) {
            case CHANGE_VALUE -> failure.when(assets).updateValue(any(), any());
            case WRITE_AUDIT -> failure.when(audit).insert(any());
            case STORE_RESULT -> failure.when(idempotency).storeResult(any(), anyLong());
        }
    }

    private void assertNothingWasSaved() {
        Asset asset = portfolio.findAsset("AAPL").orElseThrow();
        assertMoney("1000", asset.getValue());
        assertEquals(0, asset.getVersion());
        assertEquals(0, countRows("idempotency_keys"));
        assertEquals(0, countRows("audit_log"));
    }

    private void assertRetryAppliesExactlyOnce() {
        TransactionResult retry = portfolio.applyTransaction(BUY_500);
        assertFalse(retry.replayed());
        assertEquals(AuditEntry.Status.APPLIED, retry.entry().status());

        TransactionResult another = portfolio.applyTransaction(BUY_500);
        assertTrue(another.replayed());
        assertEquals(retry.entry(), another.entry());
        assertMoney("1500", valueOf("AAPL"));
    }
}
