package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.IntegrationTest;
import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.repository.AuditRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

class RollbackTest extends IntegrationTest {

    @MockitoSpyBean
    private AuditRepository audit;

    @Test
    void failureMidTransactionLeavesNothingBehind() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));
        doThrow(new IllegalStateException("crash")).when(audit).insert(any());

        assertThrows(IllegalStateException.class,
                () -> portfolio.applyTransaction(new Transaction(Transaction.Type.BUY, "AAPL", BigDecimal.valueOf(500))));

        assertMoney("1000", portfolio.getTotalValue());
        assertEquals(0, countRows("applied_transactions"));
        assertEquals(0, countRows("audit_log"));
    }
}
