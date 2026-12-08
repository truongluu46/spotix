package com.spotix.inventoryservice.data.persistence;

import com.spotix.inventoryservice.core.domain.Envelope;
import com.spotix.inventoryservice.core.ports.OutboxStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
public class JdbcOutboxStore implements OutboxStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcOutboxStore(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public void append(Envelope<?> event, String exchange, String routingKey) {
        jdbc.update("""
                INSERT INTO outbox_events(event_id, booking_id, event_type, exchange_name, routing_key, payload)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb))
                """, event.eventId(), event.bookingId(), event.type(), exchange, routingKey,
                mapper.writeValueAsString(event));
    }
}
