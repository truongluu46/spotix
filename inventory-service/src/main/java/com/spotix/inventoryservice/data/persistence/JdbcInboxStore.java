package com.spotix.inventoryservice.data.persistence;

import com.spotix.inventoryservice.core.ports.InboxStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class JdbcInboxStore implements InboxStore {
    private final JdbcTemplate jdbc;

    public JdbcInboxStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean tryInsert(String consumerName, UUID eventId) {
        return jdbc.update("""
                INSERT INTO inbox_messages(consumer_name, event_id) VALUES (?, ?)
                ON CONFLICT (consumer_name, event_id) DO NOTHING
                """, consumerName, eventId) == 1;
    }
}
