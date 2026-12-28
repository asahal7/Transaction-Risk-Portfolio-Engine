package com.abdimaalik.portfolio.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class AppliedTransactionRepository {

    private final JdbcClient jdbc;

    public AppliedTransactionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean contains(UUID transactionId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM applied_transactions WHERE transaction_id = ?)")
                .param(transactionId).query(Boolean.class).single();
    }

    public void insert(UUID transactionId) {
        jdbc.sql("INSERT INTO applied_transactions (transaction_id) VALUES (?)").param(transactionId).update();
    }
}
