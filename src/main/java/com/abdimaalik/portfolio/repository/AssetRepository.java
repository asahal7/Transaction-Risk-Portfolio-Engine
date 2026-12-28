package com.abdimaalik.portfolio.repository;

import com.abdimaalik.portfolio.model.Asset;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public class AssetRepository {

    private static final RowMapper<Asset> ASSET = (rs, row) ->
            new Asset(rs.getString("name"), rs.getBigDecimal("value"), rs.getDouble("risk"), rs.getLong("version"));

    private final JdbcClient jdbc;

    public AssetRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Asset> findAll() {
        return jdbc.sql("SELECT name, value, risk, version FROM assets ORDER BY name").query(ASSET).list();
    }

    public Optional<Asset> findByName(String name) {
        return jdbc.sql("SELECT name, value, risk, version FROM assets WHERE name = ?").param(name).query(ASSET).optional();
    }

    /** Locks the asset's row until the surrounding transaction ends and returns its current state. */
    public Optional<Asset> lockByName(String name) {
        return jdbc.sql("SELECT name, value, risk, version FROM assets WHERE name = ? FOR UPDATE")
                .param(name).query(ASSET).optional();
    }

    /** Locks every asset, in name order, until the surrounding transaction ends. */
    public List<Asset> lockAll() {
        return jdbc.sql("SELECT name, value, risk, version FROM assets ORDER BY name FOR UPDATE").query(ASSET).list();
    }

    public Asset insert(Asset asset) {
        return jdbc.sql("""
                        INSERT INTO assets (name, value, risk) VALUES (?, ?, ?)
                        RETURNING name, value, risk, version
                        """)
                .params(asset.getName(), asset.getValue(), asset.getRisk())
                .query(ASSET).single();
    }

    /** Sets the value and moves to the next version. The caller must hold the row lock. */
    public Asset updateValue(Asset locked, BigDecimal value) {
        return jdbc.sql("""
                        UPDATE assets SET value = ?, version = version + 1 WHERE name = ?
                        RETURNING name, value, risk, version
                        """)
                .params(value, locked.getName()).query(ASSET).single();
    }

    public void delete(String name) {
        jdbc.sql("DELETE FROM assets WHERE name = ?").param(name).update();
    }
}
