package com.spotix.inventoryservice;

import com.spotix.inventoryservice.core.application.ConfirmSeatUseCase;
import com.spotix.inventoryservice.core.application.ExpireSeatUseCase;
import com.spotix.inventoryservice.core.application.ReleaseSeatUseCase;
import com.spotix.inventoryservice.core.application.ReserveSeatUseCase;
import com.spotix.inventoryservice.core.domain.ConfirmSeat;
import com.spotix.inventoryservice.core.domain.Envelope;
import com.spotix.inventoryservice.core.domain.ReleaseSeat;
import com.spotix.inventoryservice.core.domain.ReserveSeat;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import com.spotix.inventoryservice.core.domain.SeatStatus;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import com.spotix.inventoryservice.core.ports.SeatStore;
import com.spotix.inventoryservice.entrypoints.scheduling.SeatExpiryJob;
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
import java.util.List;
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
    @Autowired ConfirmSeatUseCase confirm;
    @Autowired ReleaseSeatUseCase release;
    @Autowired ExpireSeatUseCase expiry;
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
        registry.add("inventory.expiry.enabled", () -> false);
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

    @Test
    void soldConfirmationReplaysFromSnapshotAfterDeadline() {
        var bookingId = UUID.randomUUID();
        reserve.execute(reserveCommand(bookingId, clock.now().plusSeconds(30)));
        var first = confirmCommand(bookingId);
        confirm.execute(first);
        confirm.execute(first);
        var seat = seats.findByShowId(showId).getFirst();
        assertThat(seat.status()).isEqualTo(SeatStatus.SOLD);
        assertThat(seat.ownerBookingId()).isEqualTo(bookingId);
        assertThat(seat.holdExpiresAt()).isNull();
        assertThat(seat.version()).isEqualTo(2);
        assertThat(outcomeTypes(first.eventId())).containsExactly("SeatSold");

        database.jdbc.update("""
                UPDATE reservations SET expires_at = clock_timestamp() - interval '1 second' WHERE booking_id = ?
                """, bookingId);
        var sold = reservations.findByBookingId(bookingId).orElseThrow();
        assertThat(sold.status()).isEqualTo(ReservationStatus.SOLD);
        assertThat(sold.amount()).isEqualTo(PRICE);
        assertThat(sold.expiresAt()).isBefore(clock.now());

        var replay = confirmCommand(bookingId);
        confirm.execute(replay);
        assertThat(outcomeTypes(replay.eventId())).containsExactly("SeatSold");
        assertThat(seats.findByShowId(showId).getFirst()).isEqualTo(seat);
        assertThat(reservations.findByBookingId(bookingId)).contains(sold);
        assertThat(database.jdbc.queryForObject("""
                SELECT payload->'payload'->>'amount' FROM outbox_events
                WHERE event_type = 'SeatSold' AND payload->>'causationId' = ?
                """, Long.class, replay.eventId().toString())).isEqualTo(PRICE);
    }

    @Test
    void lateConfirmationExpiresHoldAndEmitsBothOutcomes() {
        var bookingId = UUID.randomUUID();
        reserve.execute(reserveCommand(bookingId, clock.now().plusSeconds(30)));
        backdateHold(bookingId);
        var command = confirmCommand(bookingId);
        confirm.execute(command);
        confirm.execute(command);
        assertThat(outcomeTypes(command.eventId()))
                .containsExactlyInAnyOrder("SeatExpired", "SeatConfirmationRejected");
        var expired = reservations.findByBookingId(bookingId).orElseThrow();
        assertThat(expired.status()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(expired.reason()).isEqualTo("HOLD_EXPIRED");
        assertThat(expired.amount()).isEqualTo(PRICE);
        var available = seats.findByShowId(showId).getFirst();
        assertThat(available.status()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(available.ownerBookingId()).isNull();
        assertThat(available.holdExpiresAt()).isNull();
        assertThat(available.version()).isEqualTo(2);

        var replay = confirmCommand(bookingId);
        confirm.execute(replay);
        assertThat(outcomeTypes(replay.eventId())).containsExactly("SeatConfirmationRejected");
        assertThat(seats.findByShowId(showId).getFirst()).isEqualTo(available);
    }

    @Test
    void confirmationRollsBackOnMissingReservationOrWrongOwner() {
        var bookingId = UUID.randomUUID();
        var command = confirmCommand(bookingId);
        assertThatThrownBy(() -> confirm.execute(command)).isInstanceOf(IllegalStateException.class);
        reserve.execute(reserveCommand(bookingId, clock.now().plusSeconds(30)));
        database.jdbc.update("UPDATE show_seats SET owner_booking_id = ? WHERE id = ?", UUID.randomUUID(), seatId);
        assertThatThrownBy(() -> confirm.execute(command)).isInstanceOf(IllegalStateException.class);
        assertThat(outcomeTypes(command.eventId())).isEmpty();
        assertThat(reservations.findByBookingId(bookingId).orElseThrow().status()).isEqualTo(ReservationStatus.HELD);

        database.jdbc.update("UPDATE show_seats SET owner_booking_id = ? WHERE id = ?", bookingId, seatId);
        confirm.execute(command);
        assertThat(outcomeTypes(command.eventId())).containsExactly("SeatSold");
    }

    @Test
    void releaseFreesTheSeatOnceAndCannotAffectItsNextOwner() {
        var bookingId = UUID.randomUUID();
        reserve.execute(reserveCommand(bookingId, clock.now().plusSeconds(30)));
        var hold = reservations.findByBookingId(bookingId).orElseThrow();
        var command = releaseCommand(bookingId);
        release.execute(command);
        release.execute(command);
        assertReleaseOutcome(command, ReservationStatus.RELEASED, "RELEASED");
        var released = reservations.findByBookingId(bookingId).orElseThrow();
        assertThat(released.amount()).isEqualTo(hold.amount());
        assertThat(released.currency()).isEqualTo(hold.currency());
        assertThat(released.expiresAt()).isEqualTo(hold.expiresAt());
        var available = seats.findByShowId(showId).getFirst();
        assertThat(available.status()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(available.ownerBookingId()).isNull();
        assertThat(available.holdExpiresAt()).isNull();
        assertThat(available.version()).isEqualTo(2);

        var nextOwner = UUID.randomUUID();
        reserve.execute(reserveCommand(nextOwner, clock.now().plusSeconds(30)));
        assertThat(seats.findByShowId(showId).getFirst().ownerBookingId()).isEqualTo(nextOwner);
        assertReleasePreservesState(bookingId, ReservationStatus.RELEASED);
    }

    @Test
    void releaseBeforeReservePreventsLateHold() {
        var bookingId = UUID.randomUUID();
        var command = releaseCommand(bookingId);
        release.execute(command);
        assertReleaseOutcome(command, ReservationStatus.RELEASED, "RELEASE_BEFORE_RESERVE");
        var tombstone = reservations.findByBookingId(bookingId).orElseThrow();
        assertThat(tombstone.status()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(tombstone.reason()).isEqualTo("RELEASE_BEFORE_RESERVE");

        var late = reserveCommand(bookingId, clock.now().plusSeconds(30));
        reserve.execute(late);
        assertReleaseOutcome(late, ReservationStatus.RELEASED, "ALREADY_RELEASED");
        assertThat(reservations.findByBookingId(bookingId)).contains(tombstone);
        var seat = seats.findByShowId(showId).getFirst();
        assertThat(seat.status()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(seat.version()).isZero();
    }

    @Test
    void releasePreservesExpiredSoldAndRejectedReservations() {
        var expired = UUID.randomUUID();
        reserve.execute(reserveCommand(expired, clock.now().plusSeconds(30)));
        backdateHold(expired);
        confirm.execute(confirmCommand(expired));
        var sold = UUID.randomUUID();
        reserve.execute(reserveCommand(sold, clock.now().plusSeconds(30)));
        confirm.execute(confirmCommand(sold));
        var rejected = UUID.randomUUID();
        reserve.execute(reserveCommand(rejected, clock.now().plusSeconds(30)));

        assertReleasePreservesState(expired, ReservationStatus.EXPIRED);
        assertReleasePreservesState(sold, ReservationStatus.SOLD);
        assertReleasePreservesState(rejected, ReservationStatus.REJECTED);
    }

    @Test
    void releaseRejectsMismatchedIdentityAndOwnerWithoutConsumingMessages() {
        var bookingId = UUID.randomUUID();
        reserve.execute(reserveCommand(bookingId, clock.now().plusSeconds(30)));
        var wrongSeat = new Envelope<>(UUID.randomUUID(), "ReleaseSeat", 1, clock.now(), bookingId, null,
                bookingId, new ReleaseSeat(showId, UUID.randomUUID()));
        assertThatThrownBy(() -> release.execute(wrongSeat)).isInstanceOf(IllegalArgumentException.class);
        var command = releaseCommand(bookingId);
        var otherOwner = UUID.randomUUID();
        database.jdbc.update("UPDATE show_seats SET owner_booking_id = ? WHERE id = ?", otherOwner, seatId);
        assertThatThrownBy(() -> release.execute(command)).isInstanceOf(IllegalStateException.class);
        assertThat(seats.findByShowId(showId).getFirst().ownerBookingId()).isEqualTo(otherOwner);
        assertThat(reservations.findByBookingId(bookingId).orElseThrow().status()).isEqualTo(ReservationStatus.HELD);
        assertThat(database.jdbc.queryForObject("SELECT count(*) FROM inbox_messages", Integer.class)).isOne();
        assertThat(outcomeTypes(wrongSeat.eventId())).isEmpty();
        assertThat(outcomeTypes(command.eventId())).isEmpty();
    }

    @Test
    void failedReleaseOutboxWritePreservesHoldAndAllowsRetry() {
        var bookingId = UUID.randomUUID();
        reserve.execute(reserveCommand(bookingId, clock.now().plusSeconds(30)));
        var hold = reservations.findByBookingId(bookingId).orElseThrow();
        var seat = seats.findByShowId(showId).getFirst();
        var command = releaseCommand(bookingId);
        database.jdbc.execute("""
                ALTER TABLE outbox_events ADD CONSTRAINT reject_release CHECK (event_type <> 'SeatReleased')
                """);
        try {
            assertThatThrownBy(() -> release.execute(command)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(reservations.findByBookingId(bookingId)).contains(hold);
            assertThat(seats.findByShowId(showId).getFirst()).isEqualTo(seat);
        } finally {
            database.jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT reject_release");
        }
        release.execute(command);
        assertReleaseOutcome(command, ReservationStatus.RELEASED, "RELEASED");
    }

    @Test
    void expiryRechecksDeadlineAndIgnoresStaleCandidatesAfterRebooking() {
        var bookingId = UUID.randomUUID();
        reserve.execute(reserveCommand(bookingId, clock.now().plusSeconds(30)));
        assertThat(expiry.findDueHolds(null, 10)).isEmpty();
        expiry.execute(bookingId);
        assertThat(reservations.findByBookingId(bookingId).orElseThrow().status()).isEqualTo(ReservationStatus.HELD);

        backdateHold(bookingId);
        var candidate = expiry.findDueHolds(null, 10).getFirst();
        release.execute(releaseCommand(bookingId));
        var newOwner = UUID.randomUUID();
        reserve.execute(reserveCommand(newOwner, clock.now().plusSeconds(30)));
        expiry.execute(candidate.bookingId());
        assertThat(reservations.findByBookingId(bookingId).orElseThrow().status()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(seats.findByShowId(showId).getFirst().ownerBookingId()).isEqualTo(newOwner);
        assertThat(expiredBookings()).isEmpty();
    }

    @Test
    void failedExpiryRollsBackOnlyItsOwnSeatAndRetriesOnNextPass() {
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        reserve.execute(reserveCommand(first, clock.now().plusSeconds(30)));
        backdateHold(first);
        var firstSeat = seats.findByShowId(showId).getFirst();
        var secondSeatId = UUID.randomUUID();
        database.jdbc.update("INSERT INTO show_seats(id, show_id, seat_code, price) VALUES (?, ?, 'A2', ?)",
                secondSeatId, showId, PRICE);
        reserve.execute(new Envelope<>(UUID.randomUUID(), "ReserveSeat", 1, clock.now(), second, null,
                second, new ReserveSeat(showId, secondSeatId, clock.now().plusSeconds(30))));
        backdateHold(second);
        var job = new SeatExpiryJob(expiry, 10);
        database.jdbc.execute("""
                ALTER TABLE outbox_events ADD CONSTRAINT reject_first_expiry
                CHECK (event_type <> 'SeatExpired' OR booking_id <> '%s')
                """.formatted(first));
        try {
            job.run();
            assertThat(expiredBookings()).containsExactly(second);
            assertThat(reservations.findByBookingId(first).orElseThrow().status()).isEqualTo(ReservationStatus.HELD);
            assertThat(seats.findByShowId(showId).getFirst()).isEqualTo(firstSeat);
            assertThat(seats.findByShowId(showId).getLast().status()).isEqualTo(SeatStatus.AVAILABLE);
        } finally {
            database.jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT reject_first_expiry");
        }
        job.run();
        job.run();
        expiry.execute(first);
        assertThat(expiredBookings()).containsExactlyInAnyOrder(first, second);
        var expired = reservations.findByBookingId(first).orElseThrow();
        assertThat(expired.status()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(expired.amount()).isEqualTo(PRICE);
        assertThat(expired.reason()).isEqualTo("HOLD_EXPIRED");
        var late = confirmCommand(first);
        confirm.execute(late);
        assertThat(outcomeTypes(late.eventId())).containsExactly("SeatConfirmationRejected");
    }

    private List<UUID> expiredBookings() {
        return database.jdbc.queryForList("""
                SELECT booking_id FROM outbox_events WHERE event_type = 'SeatExpired'
                  AND routing_key = 'seat.expired' AND payload->>'causationId' IS NULL
                  AND payload->'payload'->>'reservationStatus' = 'EXPIRED'
                """, UUID.class);
    }

    private void assertReleasePreservesState(UUID bookingId, ReservationStatus status) {
        var reservation = reservations.findByBookingId(bookingId).orElseThrow();
        assertThat(reservation.status()).isEqualTo(status);
        var seat = seats.findByShowId(showId).getFirst();
        var command = releaseCommand(bookingId);
        release.execute(command);
        assertReleaseOutcome(command, status, "ALREADY_" + status.name());
        assertThat(reservations.findByBookingId(bookingId)).contains(reservation);
        assertThat(seats.findByShowId(showId).getFirst()).isEqualTo(seat);
    }

    private void assertReleaseOutcome(Envelope<?> command, ReservationStatus status, String outcome) {
        assertThat(outcomeTypes(command.eventId())).containsExactly("SeatReleased");
        assertThat(database.jdbc.queryForObject("""
                SELECT payload->'payload'->>'outcome' FROM outbox_events
                WHERE booking_id = ? AND payload->>'causationId' = ? AND routing_key = 'seat.released'
                  AND payload->'payload'->>'reservationStatus' = ?
                """, String.class, command.bookingId(), command.eventId().toString(), status.name())).isEqualTo(outcome);
    }

    private void backdateHold(UUID bookingId) {
        database.jdbc.update("""
                WITH expired AS (
                    UPDATE reservations SET expires_at = clock_timestamp() - interval '1 second'
                    WHERE booking_id = ? RETURNING expires_at, show_seat_id
                )
                UPDATE show_seats SET hold_expires_at = expired.expires_at
                FROM expired WHERE show_seats.id = expired.show_seat_id
                """, bookingId);
    }

    private Envelope<ReleaseSeat> releaseCommand(UUID bookingId) {
        return new Envelope<>(UUID.randomUUID(), "ReleaseSeat", 1, clock.now(), bookingId, null,
                bookingId, new ReleaseSeat(showId, seatId));
    }

    private Envelope<ReserveSeat> reserveCommand(UUID bookingId, Instant deadline) {
        return new Envelope<>(UUID.randomUUID(), "ReserveSeat", 1, clock.now(), bookingId, null,
                bookingId, new ReserveSeat(showId, seatId, deadline));
    }

    private Envelope<ConfirmSeat> confirmCommand(UUID bookingId) {
        return new Envelope<>(UUID.randomUUID(), "ConfirmSeat", 1, clock.now(), bookingId, null,
                bookingId, new ConfirmSeat(showId, seatId));
    }

    private List<String> outcomeTypes(UUID cause) {
        return database.jdbc.queryForList("SELECT event_type FROM outbox_events WHERE payload->>'causationId' = ?",
                String.class, cause.toString());
    }
}
