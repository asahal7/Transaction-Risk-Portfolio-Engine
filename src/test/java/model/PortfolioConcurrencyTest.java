package model;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stress test for the portfolio's core correctness guarantees under heavy
 * concurrent load against a single, deliberately contended asset row.
 *
 * <p>Every unique transaction is submitted twice, back-to-back, so the
 * original and its replay are picked up by different threads at almost the
 * same moment, producing genuine duplicate races. Sells are sized so the
 * balance hovers near zero, forcing constant overdraft attempts.
 *
 * <p>Asserted invariants:
 * <ul>
 *   <li><b>At-most-once:</b> no transaction id is applied more than once.</li>
 *   <li><b>No lost updates:</b> the final balance equals the initial balance
 *       plus the exact sum of every applied transaction's delta.</li>
 *   <li><b>No overselling:</b> the balance is never negative after any
 *       committed transaction.</li>
 *   <li><b>Full auditability:</b> every submission is either applied or
 *       rejected with an audited reason, including duplicates that race each
 *       other; no submission ends in an exception.</li>
 * </ul>
 */
@Testcontainers
class PortfolioConcurrencyTest {

    private static final int THREADS = 16;
    private static final int UNIQUE_TRANSACTIONS = 2_000;
    private static final int SUBMISSIONS_PER_TRANSACTION = 2; // original + replay
    private static final long INITIAL_BALANCE = 1_000;
    private static final String ASSET = "HOT";
    private static final long SEED = 42;

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    static DataSource dataSource;

    @BeforeAll
    static void setUpDatabase() throws IOException, SQLException {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(POSTGRES.getJdbcUrl());
        ds.setUser(POSTGRES.getUsername());
        ds.setPassword(POSTGRES.getPassword());
        dataSource = ds;

        String schema = Files.readString(Path.of("db/schema.sql"));
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute(schema);
        }
    }

    @Test
    void concurrentContendedTransactionsPreserveAllInvariants() throws Exception {
        Portfolio portfolio = new Portfolio(dataSource);
        portfolio.addAsset(new Asset(ASSET, INITIAL_BALANCE, 0.5));

        // Whole-number amounts keep the double arithmetic exact, so the final
        // balance can be reconciled with assertEquals and no tolerance.
        Random random = new Random(SEED);
        Map<UUID, Long> deltaById = new HashMap<>();
        List<Transaction> submissions = new ArrayList<>(UNIQUE_TRANSACTIONS * SUBMISSIONS_PER_TRANSACTION);
        for (int i = 0; i < UNIQUE_TRANSACTIONS; i++) {
            boolean buy = random.nextBoolean();
            long amount = buy ? 1 + random.nextInt(100) : 1 + random.nextInt(150);
            Transaction tx = new Transaction(buy ? Transaction.Type.BUY : Transaction.Type.SELL, ASSET, amount);
            deltaById.put(tx.getId(), buy ? amount : -amount);
            for (int s = 0; s < SUBMISSIONS_PER_TRANSACTION; s++) {
                submissions.add(tx); // adjacent copies → raced by different threads
            }
        }

        AtomicInteger next = new AtomicInteger();
        AtomicInteger blockedByIdempotencyKey = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch startGate = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        List<Future<?>> workers = new ArrayList<>();
        for (int t = 0; t < THREADS; t++) {
            workers.add(pool.submit(() -> {
                startGate.await();
                int i;
                while ((i = next.getAndIncrement()) < submissions.size()) {
                    try {
                        portfolio.applyTransaction(submissions.get(i));
                    } catch (RuntimeException e) {
                        if (isUniqueViolation(e)) {
                            blockedByIdempotencyKey.incrementAndGet();
                        } else {
                            unexpected.add(e);
                        }
                    }
                }
                return null;
            }));
        }

        long start = System.nanoTime();
        startGate.countDown();
        for (Future<?> w : workers) {
            w.get();
        }
        long elapsedNanos = System.nanoTime() - start;
        pool.shutdown();
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));

        // ---- Gather results straight from the database ----
        Set<UUID> appliedIds = new HashSet<>();
        int appliedRows = 0;
        int auditApplied = 0;
        int auditDuplicateRejected = 0;
        int auditInsufficientRejected = 0;
        int auditOtherRejected = 0;
        int auditRejectedEntries = 0;
        Set<UUID> auditAppliedIds = new HashSet<>();
        double minCommittedBalance = Double.MAX_VALUE;

        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT transaction_id FROM applied_transactions")) {
                while (rs.next()) {
                    appliedIds.add((UUID) rs.getObject(1));
                    appliedRows++;
                }
            }
            // after_total_value is read while the asset row lock is held, so it
            // is the exact committed balance after each applied transaction.
            try (ResultSet rs = st.executeQuery(
                    "SELECT transaction_id, after_total_value FROM audit_log WHERE status = 'APPLIED'")) {
                while (rs.next()) {
                    auditApplied++;
                    auditAppliedIds.add((UUID) rs.getObject(1));
                    minCommittedBalance = Math.min(minCommittedBalance, rs.getDouble(2));
                }
            }
            try (ResultSet rs = st.executeQuery(
                    "SELECT r.code, COUNT(*) FROM audit_log a " +
                    "JOIN audit_rejection_reasons r ON r.audit_entry_id = a.id " +
                    "WHERE a.status = 'REJECTED' GROUP BY r.code")) {
                while (rs.next()) {
                    switch (RejectionReason.Code.valueOf(rs.getString(1))) {
                        case DUPLICATE_TRANSACTION -> auditDuplicateRejected = rs.getInt(2);
                        case INSUFFICIENT_ASSET_VALUE -> auditInsufficientRejected = rs.getInt(2);
                        default -> auditOtherRejected += rs.getInt(2);
                    }
                }
            }
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM audit_log WHERE status = 'REJECTED'")) {
                rs.next();
                auditRejectedEntries = rs.getInt(1);
            }
        }

        long expectedBalance = INITIAL_BALANCE;
        for (UUID id : appliedIds) {
            expectedBalance += deltaById.get(id);
        }
        double finalBalance = portfolio.getAssetValue(ASSET);

        int totalSubmissions = submissions.size();
        int duplicatesBlocked = auditDuplicateRejected + blockedByIdempotencyKey.get();
        double seconds = elapsedNanos / 1e9;

        System.out.printf("""

                ===== Concurrency stress test: single contended asset row =====
                Threads                         : %d
                Submissions                     : %,d  (%,d unique transactions x %d)
                Applied                         : %,d
                Rejected — insufficient value   : %,d
                Duplicates blocked              : %,d  (%,d audited, %,d unaudited PK exceptions)
                Unexpected errors               : %d
                Final balance / expected        : %,.0f / %,d
                Lowest committed balance        : %,.0f
                Wall time                       : %.2f s
                Throughput                      : %,.0f tx/s
                ===============================================================
                %n""",
                THREADS,
                totalSubmissions, UNIQUE_TRANSACTIONS, SUBMISSIONS_PER_TRANSACTION,
                appliedRows,
                auditInsufficientRejected,
                duplicatesBlocked, auditDuplicateRejected, blockedByIdempotencyKey.get(),
                unexpected.size(),
                finalBalance, expectedBalance,
                minCommittedBalance,
                seconds,
                totalSubmissions / seconds);

        // ---- Invariants ----
        assertTrue(unexpected.isEmpty(), () -> "Unexpected failures: " + unexpected);

        // At-most-once: one row per id, one APPLIED audit entry per id.
        assertEquals(appliedIds.size(), appliedRows);
        assertEquals(appliedRows, auditApplied, "every application must be audited exactly once");
        assertEquals(appliedIds, auditAppliedIds);

        // No lost updates: balance reconciles exactly with the applied ledger.
        assertEquals((double) expectedBalance, finalBalance);

        // No overselling.
        assertTrue(minCommittedBalance >= 0, "balance went negative: " + minCommittedBalance);
        assertTrue(finalBalance >= 0);

        // Full auditability: racing duplicates are rejected and audited, never
        // left to fail on the applied_transactions primary key.
        assertEquals(0, blockedByIdempotencyKey.get(),
                "duplicates must be audited rejections, not primary-key exceptions");

        // Full accounting: every submission has exactly one audited outcome.
        assertEquals(0, auditOtherRejected);
        assertEquals(auditRejectedEntries, auditDuplicateRejected + auditInsufficientRejected,
                "each rejection carries exactly one reason in this workload");
        assertEquals(totalSubmissions, appliedRows + auditRejectedEntries);

        // Sanity: the workload actually exercised every path.
        assertTrue(appliedRows > 0);
        assertTrue(auditInsufficientRejected > 0, "workload should trigger overdraft attempts");
        assertTrue(duplicatesBlocked > 0, "workload should trigger duplicate submissions");

        System.out.println("All invariants held: 0 double-applies, 0 lost updates, 0 oversells, "
                + "every submission audited.");
    }

    /** True if the failure was Postgres rejecting a second insert of the same transaction id. */
    private static boolean isUniqueViolation(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
