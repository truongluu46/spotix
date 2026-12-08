package com.spotix.inventoryservice.data.persistence;

import com.spotix.inventoryservice.core.domain.Event;
import com.spotix.inventoryservice.core.domain.Page;
import com.spotix.inventoryservice.core.domain.PageRequest;
import com.spotix.inventoryservice.core.ports.EventStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcEventStore implements EventStore {
    private static final String COLUMNS = "e.id, e.title, e.description, e.venue, e.created_at";
    private static final String PUBLIC_EVENT = """
            EXISTS (SELECT 1 FROM shows s WHERE s.event_id = e.id AND s.status = 'PUBLISHED')
            """;
    private static final RowMapper<Event> MAPPER = (rs, row) -> new Event(
            rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("description"),
            rs.getString("venue"), rs.getTimestamp("created_at").toInstant());
    private final JdbcTemplate jdbc;

    public JdbcEventStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<Event> findPublished(PageRequest page) {
        long total = jdbc.queryForObject("SELECT count(*) FROM events e WHERE " + PUBLIC_EVENT, Long.class);
        var items = jdbc.query("SELECT " + COLUMNS + " FROM events e WHERE " + PUBLIC_EVENT
                        + " ORDER BY e.created_at DESC, e.id DESC LIMIT ? OFFSET ?",
                MAPPER, page.size(), page.offset());
        return new Page<>(items, page.page(), page.size(), total);
    }

    @Override
    public Optional<Event> findPublishedById(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM events e WHERE e.id = ? AND " + PUBLIC_EVENT,
                MAPPER, id).stream().findFirst();
    }

    @Override
    public boolean exists(UUID id) {
        return jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM events WHERE id = ?)", Boolean.class, id);
    }

    @Override
    public Event insert(UUID id, String title, String description, String venue) {
        return jdbc.queryForObject("""
                INSERT INTO events(id, title, description, venue) VALUES (?, ?, ?, ?)
                RETURNING id, title, description, venue, created_at
                """, MAPPER, id, title, description, venue);
    }
}
