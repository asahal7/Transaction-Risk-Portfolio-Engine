package com.abdimaalik.portfolio.api;

import com.abdimaalik.portfolio.repository.AuditRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

class ApiFailureTest extends ApiIntegrationTest {

    @MockitoSpyBean
    private AuditRepository audit;

    @Test
    void unexpectedErrorHidesDetailsAndTheRequestCanBeRetried() {
        addAsset("AAPL", "1000", "0.2");
        doThrow(new IllegalStateException("secret internals")).doCallRealMethod().when(audit).insert(any());

        Response failed = trade("k1", "BUY", "AAPL", "500").assertProblem(500, "INTERNAL_ERROR");
        assertFalse(failed.body().contains("secret"));
        assertMoney("1000", valueOf("AAPL"));

        Response retry = trade("k1", "BUY", "AAPL", "500");
        assertEquals(201, retry.status());
        assertTrue(retry.raw().headers().firstValue("Idempotency-Replayed").isEmpty());
        assertMoney("1500", valueOf("AAPL"));
    }

    @Test
    void unavailableDatabaseIsReportedAsSuch() {
        doThrow(new CannotGetJdbcConnectionException("db-host:5432 refused")).when(audit).count();

        Response response = get("/api/audit-log").assertProblem(503, "DATABASE_UNAVAILABLE");
        assertFalse(response.body().contains("db-host"));
    }
}
