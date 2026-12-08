package com.spotix.inventoryservice;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_DB_URL", matches = ".+")
class InventorySchemaTests {
    static PostgresTestDatabase database;
    UUID eventId;
    UUID showId;

    @BeforeAll
    static void migrate() {
        database = new PostgresTestDatabase();
    }

    @AfterAll
    static void cleanup() {
        if (database != null) database.close();
    }

    @BeforeEach
    void seed() {
        database.jdbc.execute("TRUNCATE reservations, show_seats, shows, events");
        eventId = UUID.randomUUID();
        showId = UUID.randomUUID();
        database.jdbc.update("INSERT INTO events(id, title, venue) VALUES (?, 'Concert', 'Hall')", eventId);
        database.jdbc.update("""
                INSERT INTO shows(id, event_id, starts_at, sale_opens_at, sale_closes_at, status)
                VALUES (?, ?, '2030-01-01T12:00:00Z', '2029-01-01T00:00:00Z', '2030-01-01T11:00:00Z', 'PUBLISHED')
                """, showId, eventId);
    }

    @Test
    void migrationCanBeValidatedAndRunAgainWithoutChangingSchema() {
        database.flyway.validate();
        assertThat(database.flyway.migrate().migrationsExecuted).isZero();
        assertThat(database.jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = ? AND table_name <> 'flyway_schema_history'
                """, String.class, database.schema))
                .containsExactlyInAnyOrder("events", "shows", "show_seats", "reservations",
                        "inbox_messages", "outbox_events");
    }

    @Test
    void invalidSaleWindowAndMissingEventAreRejected() {
        assertThatThrownBy(() -> database.jdbc.update("""
                INSERT INTO shows(id, event_id, starts_at, sale_opens_at, sale_closes_at, status)
                VALUES (?, ?, '2030-01-01T12:00:00Z', '2030-01-01T13:00:00Z', '2030-01-01T11:00:00Z', 'DRAFT')
                """, UUID.randomUUID(), eventId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.jdbc.update("""
                INSERT INTO shows(id, event_id, starts_at, sale_opens_at, sale_closes_at, status)
                VALUES (?, ?, '2030-01-01T12:00:00Z', '2029-01-01T00:00:00Z', '2030-01-01T11:00:00Z', 'DRAFT')
                """, UUID.randomUUID(), UUID.randomUUID())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void seatCodeIsUniquePerShowAndStateConstraintsAreEnforced() {
        database.jdbc.update("INSERT INTO show_seats(id, show_id, seat_code, price) VALUES (?, ?, 'A1', 100000)",
                UUID.randomUUID(), showId);
        assertThatThrownBy(() -> database.jdbc.update(
                "INSERT INTO show_seats(id, show_id, seat_code, price) VALUES (?, ?, 'A1', 200000)",
                UUID.randomUUID(), showId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.jdbc.update(
                "INSERT INTO show_seats(id, show_id, seat_code, price, status) VALUES (?, ?, 'A2', 100000, 'HELD')",
                UUID.randomUUID(), showId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.jdbc.update(
                "INSERT INTO show_seats(id, show_id, seat_code, price) VALUES (?, ?, 'A3', 0)",
                UUID.randomUUID(), showId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void releaseBeforeReserveCanBeStoredButHeldReservationRequiresSnapshot() {
        database.jdbc.update("""
                INSERT INTO reservations(booking_id, show_id, show_seat_id, status, reason)
                VALUES (?, ?, ?, 'RELEASED', 'RELEASE_BEFORE_RESERVE')
                """, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertThatThrownBy(() -> database.jdbc.update("""
                INSERT INTO reservations(booking_id, show_id, show_seat_id, status)
                VALUES (?, ?, ?, 'HELD')
                """, UUID.randomUUID(), showId, UUID.randomUUID())).isInstanceOf(DataIntegrityViolationException.class);
    }
}
