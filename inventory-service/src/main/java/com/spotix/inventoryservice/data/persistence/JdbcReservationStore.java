package com.spotix.inventoryservice.data.persistence;

import com.spotix.inventoryservice.core.domain.Reservation;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcReservationStore implements ReservationStore {
    private final JdbcTemplate jdbc;

    public JdbcReservationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Reservation> findByBookingId(UUID bookingId) {
        return jdbc.query("""
                SELECT booking_id, show_id, show_seat_id, status, amount, currency, expires_at,
                       reason, created_at, updated_at
                FROM reservations WHERE booking_id = ?
                """, (rs, row) -> {
            var expiry = rs.getTimestamp("expires_at");
            return new Reservation(rs.getObject("booking_id", UUID.class), rs.getObject("show_id", UUID.class),
                    rs.getObject("show_seat_id", UUID.class), ReservationStatus.valueOf(rs.getString("status")),
                    rs.getObject("amount", Long.class), rs.getString("currency"),
                    expiry == null ? null : expiry.toInstant(), rs.getString("reason"),
                    rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
        }, bookingId).stream().findFirst();
    }
}
