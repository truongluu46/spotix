package com.spotix.inventoryservice.data.persistence;

import com.spotix.inventoryservice.core.domain.Reservation;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcReservationStore implements ReservationStore {
    private static final String COLUMNS = """
            booking_id, show_id, show_seat_id, status, amount, currency, expires_at, reason, created_at, updated_at
            """;
    private static final RowMapper<Reservation> MAPPER = (rs, row) -> {
        var expiry = rs.getTimestamp("expires_at");
        return new Reservation(rs.getObject("booking_id", UUID.class), rs.getObject("show_id", UUID.class),
                rs.getObject("show_seat_id", UUID.class), ReservationStatus.valueOf(rs.getString("status")),
                rs.getObject("amount", Long.class), rs.getString("currency"),
                expiry == null ? null : expiry.toInstant(), rs.getString("reason"),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
    };
    private final JdbcTemplate jdbc;

    public JdbcReservationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Reservation> findByBookingId(UUID bookingId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM reservations WHERE booking_id = ?", MAPPER, bookingId)
                .stream().findFirst();
    }

    @Override
    public boolean insertIfAbsent(UUID bookingId, UUID showId, UUID seatId, ReservationStatus status, String reason) {
        return jdbc.update("""
                INSERT INTO reservations(booking_id, show_id, show_seat_id, status, reason)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (booking_id) DO NOTHING
                """, bookingId, showId, seatId, status.name(), reason) == 1;
    }

    @Override
    public Optional<Reservation> lockByBookingId(UUID bookingId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM reservations WHERE booking_id = ? FOR UPDATE",
                MAPPER, bookingId).stream().findFirst();
    }

    @Override
    public List<DueHold> findDueHolds(DueHold after, int limit) {
        String due = """
                SELECT booking_id, expires_at FROM reservations
                WHERE status = 'HELD' AND expires_at <= statement_timestamp()
                """;
        String order = " ORDER BY expires_at, booking_id LIMIT ?";
        RowMapper<DueHold> mapper = (rs, row) ->
                new DueHold(rs.getObject("booking_id", UUID.class), rs.getTimestamp("expires_at").toInstant());
        if (after == null) {
            return jdbc.query(due + order, mapper, limit);
        }
        return jdbc.query(due + "AND (expires_at, booking_id) > (?, ?)" + order,
                mapper, Timestamp.from(after.expiresAt()), after.bookingId(), limit);
    }

    @Override
    public Optional<Reservation> lockDueHold(UUID bookingId) {
        return jdbc.query("SELECT " + COLUMNS + """
                FROM reservations
                WHERE booking_id = ? AND status = 'HELD' AND expires_at <= statement_timestamp()
                FOR UPDATE SKIP LOCKED
                """, MAPPER, bookingId).stream().findFirst();
    }

    @Override
    public Reservation updateOutcome(UUID bookingId, ReservationStatus status, Long amount, String currency,
                                     Instant expiresAt, String reason) {
        return jdbc.queryForObject("""
                UPDATE reservations
                SET status = ?, amount = ?, currency = ?, expires_at = ?, reason = ?, updated_at = clock_timestamp()
                WHERE booking_id = ? RETURNING
                """ + COLUMNS, MAPPER, status.name(), amount, currency,
                expiresAt == null ? null : Timestamp.from(expiresAt), reason, bookingId);
    }
}
