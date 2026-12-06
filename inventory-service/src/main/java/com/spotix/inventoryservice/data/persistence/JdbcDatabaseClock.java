package com.spotix.inventoryservice.data.persistence;

import com.spotix.inventoryservice.core.ports.DatabaseClock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.sql.Timestamp;
import java.time.Instant;

@Component
public class JdbcDatabaseClock implements DatabaseClock {
    private final JdbcTemplate jdbc;

    public JdbcDatabaseClock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Instant now() {
        return jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
    }
}
