package com.spotix.inventoryservice;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = {"inventory.expiry.enabled=true", "inventory.expiry.delay-ms=100",
        "inventory.expiry.batch-size=1"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_DB_URL", matches = ".+")
class SeatExpiryJobIntegrationTests {
    static PostgresTestDatabase database;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        database = new PostgresTestDatabase();
        registry.add("spring.datasource.url", () -> database.url);
        registry.add("spring.datasource.username", () -> database.username);
        registry.add("spring.datasource.password", () -> database.password);
        registry.add("spring.flyway.default-schema", () -> database.schema);
        registry.add("spring.flyway.schemas", () -> database.schema);
        registry.add("inventory.jwt.public-key", () -> "");
    }

    @AfterAll
    static void cleanup() {
        if (database != null) database.close();
    }

    @Test
    void schedulerReleasesAbandonedHoldsAcrossBatchesWithoutCommands() {
        var event = UUID.randomUUID();
        var show = UUID.randomUUID();
        database.jdbc.update("INSERT INTO events(id, title, venue) VALUES (?, 'Concert', 'Hall')", event);
        database.jdbc.update("""
                INSERT INTO shows(id, event_id, starts_at, sale_opens_at, sale_closes_at, status)
                VALUES (?, ?, now() + interval '2 hours', now() - interval '1 hour',
                        now() + interval '1 hour', 'PUBLISHED')
                """, show, event);
        // Identical deadlines exercise the booking_id tie-breaker with one seat per batch.
        database.jdbc.update("""
                WITH held AS (
                    INSERT INTO show_seats(id, show_id, seat_code, price, status, owner_booking_id, hold_expires_at)
                    SELECT gen_random_uuid(), ?, code, 100000, 'HELD', gen_random_uuid(), now() - interval '1 second'
                    FROM (VALUES ('A1'), ('A2')) AS seats(code) RETURNING *
                )
                INSERT INTO reservations(booking_id, show_id, show_seat_id, status, amount, currency, expires_at)
                SELECT owner_booking_id, show_id, id, status, price, currency, hold_expires_at FROM held
                """, show);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(database.jdbc.queryForObject("""
                        SELECT count(*) FROM reservations WHERE status = 'EXPIRED'
                        """, Integer.class)).isEqualTo(2));
        assertThat(database.jdbc.queryForObject("""
                SELECT count(*) FROM show_seats WHERE status = 'AVAILABLE' AND version = 1
                """, Integer.class)).isEqualTo(2);
        assertThat(database.jdbc.queryForList("SELECT event_type FROM outbox_events", String.class))
                .containsExactly("SeatExpired", "SeatExpired");
        assertThat(database.jdbc.queryForObject("SELECT count(*) FROM inbox_messages", Integer.class)).isZero();
    }
}
