package com.spotix.inventoryservice.data.persistence;

import com.spotix.inventoryservice.core.domain.Show;
import com.spotix.inventoryservice.core.domain.ShowStatus;
import com.spotix.inventoryservice.core.ports.ShowStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcShowStore implements ShowStore {
    private static final String COLUMNS = "id, event_id, starts_at, sale_opens_at, sale_closes_at, status";
    private static final RowMapper<Show> MAPPER = (rs, row) -> new Show(
            rs.getObject("id", UUID.class), rs.getObject("event_id", UUID.class),
            rs.getTimestamp("starts_at").toInstant(), rs.getTimestamp("sale_opens_at").toInstant(),
            rs.getTimestamp("sale_closes_at").toInstant(), ShowStatus.valueOf(rs.getString("status")));
    private final JdbcTemplate jdbc;

    public JdbcShowStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Show> findPublishedByEventId(UUID eventId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM shows WHERE event_id = ? AND status = 'PUBLISHED'"
                + " ORDER BY starts_at ASC, id ASC", MAPPER, eventId);
    }

    @Override
    public Optional<Show> findPublishedById(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM shows WHERE id = ? AND status = 'PUBLISHED'",
                MAPPER, id).stream().findFirst();
    }

    @Override
    public void insert(Show show) {
        jdbc.update("""
                INSERT INTO shows(id, event_id, starts_at, sale_opens_at, sale_closes_at, status)
                VALUES (?, ?, ?, ?, ?, ?)
                """, show.id(), show.eventId(), Timestamp.from(show.startsAt()), Timestamp.from(show.saleOpensAt()),
                Timestamp.from(show.saleClosesAt()), show.status().name());
    }

    @Override
    public Optional<Show> lockForUpdate(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM shows WHERE id = ? FOR UPDATE", MAPPER, id)
                .stream().findFirst();
    }

    @Override
    public Optional<Show> lockShared(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM shows WHERE id = ? FOR SHARE", MAPPER, id)
                .stream().findFirst();
    }

    @Override
    public Show publish(UUID id) {
        return jdbc.queryForObject("UPDATE shows SET status = 'PUBLISHED' WHERE id = ? RETURNING " + COLUMNS,
                MAPPER, id);
    }
}
