package com.spotix.inventoryservice.data.persistence;

import com.spotix.inventoryservice.core.domain.SeatStatus;
import com.spotix.inventoryservice.core.domain.ShowSeat;
import com.spotix.inventoryservice.core.ports.SeatStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcSeatStore implements SeatStore {
    private static final String COLUMNS =
            "id, show_id, seat_code, price, currency, status, owner_booking_id, hold_expires_at, version";
    private static final RowMapper<ShowSeat> MAPPER = (rs, row) -> {
        var expiry = rs.getTimestamp("hold_expires_at");
        return new ShowSeat(rs.getObject("id", UUID.class), rs.getObject("show_id", UUID.class),
                rs.getString("seat_code"), rs.getLong("price"), rs.getString("currency"),
                SeatStatus.valueOf(rs.getString("status")), rs.getObject("owner_booking_id", UUID.class),
                expiry == null ? null : expiry.toInstant(), rs.getLong("version"));
    };
    private final JdbcTemplate jdbc;

    public JdbcSeatStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ShowSeat> findByShowId(UUID showId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM show_seats WHERE show_id = ? ORDER BY seat_code ASC, id ASC",
                MAPPER, showId);
    }

    @Override
    public boolean existsForShow(UUID showId) {
        return jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM show_seats WHERE show_id = ?)",
                Boolean.class, showId);
    }

    @Override
    public void insertAll(List<ShowSeat> seats) {
        jdbc.batchUpdate("INSERT INTO show_seats(id, show_id, seat_code, price) VALUES (?, ?, ?, ?)",
                seats, seats.size(), (statement, seat) -> {
                    statement.setObject(1, seat.id());
                    statement.setObject(2, seat.showId());
                    statement.setString(3, seat.seatCode());
                    statement.setLong(4, seat.price());
                });
    }

    @Override
    public Optional<ShowSeat> lockById(UUID id, UUID showId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM show_seats WHERE id = ? AND show_id = ? FOR UPDATE",
                MAPPER, id, showId).stream().findFirst();
    }

    @Override
    public void hold(UUID id, UUID showId, UUID bookingId, Instant expiresAt) {
        int updated = jdbc.update("""
                UPDATE show_seats SET status = 'HELD', owner_booking_id = ?, hold_expires_at = ?, version = version + 1
                WHERE id = ? AND show_id = ? AND status = 'AVAILABLE'
                """, bookingId, Timestamp.from(expiresAt), id, showId);
        if (updated != 1) {
            throw new IllegalStateException("Locked seat could not be held");
        }
    }

    @Override
    public boolean sell(UUID id, UUID showId, UUID bookingId) {
        return jdbc.update("""
                UPDATE show_seats SET status = 'SOLD', hold_expires_at = NULL, version = version + 1
                WHERE id = ? AND show_id = ? AND status = 'HELD' AND owner_booking_id = ?
                  AND hold_expires_at > clock_timestamp()
                """, id, showId, bookingId) == 1;
    }

    @Override
    public void release(UUID id, UUID showId, UUID bookingId) {
        int updated = jdbc.update("""
                UPDATE show_seats
                SET status = 'AVAILABLE', owner_booking_id = NULL, hold_expires_at = NULL, version = version + 1
                WHERE id = ? AND show_id = ? AND status = 'HELD' AND owner_booking_id = ?
                """, id, showId, bookingId);
        if (updated != 1) {
            throw new IllegalStateException("Locked seat could not be released");
        }
    }
}
