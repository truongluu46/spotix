package com.spotix.inventoryservice;

import com.spotix.inventoryservice.core.application.ReserveSeatUseCase;
import com.spotix.inventoryservice.core.domain.Envelope;
import com.spotix.inventoryservice.core.domain.ReserveSeat;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import com.spotix.inventoryservice.core.domain.SeatStatus;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import com.spotix.inventoryservice.core.ports.SeatStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_DB_URL", matches = ".+")
class ReservationIntegrationTests {
    private static final long PRICE = 3_000_000_000L;
    static PostgresTestDatabase database;

    @Autowired ReserveSeatUseCase reserve;
    @Autowired ReservationStore reservations;
    @Autowired SeatStore seats;
    @Autowired DatabaseClock clock;

    UUID showId;
    UUID seatId;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        database = new PostgresTestDatabase();
        registry.add("spring.datasource.url", () -> database.url);
        registry.add("spring.datasource.username", () -> database.username);
        registry.add("spring.datasource.password", () -> database.password);
        registry.add("spring.flyway.default-schema", () -> database.schema);
        registry.add("spring.flyway.schemas", () -> database.schema);
        registry.add("inventory.jwt.public-key", () -> "");
        registry.add("inventory.hold-duration-seconds", () -> 300);
    }

    @AfterAll
    static void cleanup() {
        if (database != null) database.close();
    }

    @BeforeEach
    void fixture() {
        database.jdbc.execute("TRUNCATE inbox_messages, outbox_events, reservations, show_seats, shows, events");
        var eventId = UUID.randomUUID();
        showId = UUID.randomUUID();
        seatId = UUID.randomUUID();
        database.jdbc.update("INSERT INTO events(id, title, venue) VALUES (?, 'Concert', 'Hall')", eventId);
        database.jdbc.update("""
                INSERT INTO shows(id, event_id, starts_at, sale_opens_at, sale_closes_at, status)
                VALUES (?, ?, now() + interval '2 hours', now() - interval '1 hour',
                        now() + interval '1 hour', 'PUBLISHED')
                """, showId, eventId);
        database.jdbc.update("INSERT INTO show_seats(id, show_id, seat_code, price) VALUES (?, ?, 'A1', ?)",
                seatId, showId, PRICE);
    }

    @Test
    void repeatedReserveUsesStoredPriceAndExpiryAndCannotGiveSeatToAnotherBooking() {
        var original = reserveCommand(UUID.randomUUID(), clock.now().plusSeconds(30));
        reserve.execute(original);
        var hold = reservations.findByBookingId(original.bookingId()).orElseThrow();
        assertThat(hold.status()).isEqualTo(ReservationStatus.HELD);
        assertThat(hold.amount()).isEqualTo(PRICE);
        assertThat(seats.findByShowId(showId).getFirst().holdExpiresAt()).isEqualTo(hold.expiresAt());

        reserve.execute(original);
        var replay = reserveCommand(original.bookingId(), clock.now().minusSeconds(1));
        reserve.execute(replay);
        var competitor = reserveCommand(UUID.randomUUID(), clock.now().plusSeconds(30));
        reserve.execute(competitor);
        assertThat(reservations.findByBookingId(original.bookingId())).contains(hold);
        assertThat(reservations.findByBookingId(competitor.bookingId()).orElseThrow().reason())
                .isEqualTo("SEAT_UNAVAILABLE");
        assertThat(seats.findByShowId(showId).getFirst().ownerBookingId()).isEqualTo(original.bookingId());
        assertThat(database.jdbc.queryForObject("SELECT count(*) FROM inbox_messages", Integer.class)).isEqualTo(3);
        assertThat(database.jdbc.queryForList("""
                SELECT payload->'payload'->>'holdExpiresAt' FROM outbox_events
                WHERE event_type = 'SeatReserved' AND routing_key = 'seat.reserved'
                  AND payload->'payload'->>'amount' = ? AND payload->>'bookingId' = ?
                """, String.class, Long.toString(PRICE), original.bookingId().toString()))
                .hasSize(2).allSatisfy(value -> assertThat(Instant.parse(value)).isEqualTo(hold.expiresAt()));
        assertThat(outcomeTypes(replay.eventId())).containsExactly("SeatReserved");
    }

    @Test
    void expiredCommandRecordsRejectionWithoutHoldingSeat() {
        var command = reserveCommand(UUID.randomUUID(), clock.now().minusSeconds(1));
        reserve.execute(command);
        var rejection = reservations.findByBookingId(command.bookingId()).orElseThrow();
        assertThat(rejection.status()).isEqualTo(ReservationStatus.REJECTED);
        assertThat(rejection.reason()).isEqualTo("COMMAND_EXPIRED");
        assertThat(seats.findByShowId(showId).getFirst().status()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(outcomeTypes(command.eventId())).containsExactly("SeatRejected");
    }

    @Test
    void outboxFailureRollsBackInboxReservationAndSeatThenAllowsRetry() {
        var command = reserveCommand(UUID.randomUUID(), clock.now().plusSeconds(30));
        database.jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_holds CHECK (event_type <> 'SeatReserved')");
        try {
            assertThatThrownBy(() -> reserve.execute(command)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(reservations.findByBookingId(command.bookingId())).isEmpty();
            assertThat(seats.findByShowId(showId).getFirst().status()).isEqualTo(SeatStatus.AVAILABLE);
            assertThat(database.jdbc.queryForObject("SELECT count(*) FROM inbox_messages", Integer.class)).isZero();
        } finally {
            database.jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT reject_holds");
        }
        reserve.execute(command);
        assertThat(outcomeTypes(command.eventId())).containsExactly("SeatReserved");
    }

    private Envelope<ReserveSeat> reserveCommand(UUID bookingId, Instant deadline) {
        return new Envelope<>(UUID.randomUUID(), "ReserveSeat", 1, clock.now(), bookingId, null,
                bookingId, new ReserveSeat(showId, seatId, deadline));
    }

    private java.util.List<String> outcomeTypes(UUID cause) {
        return database.jdbc.queryForList("SELECT event_type FROM outbox_events WHERE payload->>'causationId' = ?",
                String.class, cause.toString());
    }
}
