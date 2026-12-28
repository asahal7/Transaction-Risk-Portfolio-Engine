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
            new Asset(rs.getString("name"), rs.getBigDecimal("value"), rs.getDouble("risk"));

    private final JdbcClient jdbc;

    public AssetRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Asset> findAll() {
        return jdbc.sql("SELECT name, value, risk FROM assets ORDER BY name").query(ASSET).list();
    }

    public Optional<Asset> findByName(String name) {
        return jdbc.sql("SELECT name, value, risk FROM assets WHERE name = ?").param(name).query(ASSET).optional();
    }

    /** Locks the asset's row until the surrounding transaction ends and returns its current state. */
    public Optional<Asset> lockByName(String name) {
        return jdbc.sql("SELECT name, value, risk FROM assets WHERE name = ? FOR UPDATE")
                .param(name).query(ASSET).optional();
    }

    public void insert(Asset asset) {
        jdbc.sql("INSERT INTO assets (name, value, risk) VALUES (?, ?, ?)")
                .params(asset.getName(), asset.getValue(), asset.getRisk())
                .update();
    }

    public void updateValue(String name, BigDecimal value) {
        jdbc.sql("UPDATE assets SET value = ? WHERE name = ?").params(value, name).update();
    }

    public void delete(String name) {
        jdbc.sql("DELETE FROM assets WHERE name = ?").param(name).update();
    }
}
