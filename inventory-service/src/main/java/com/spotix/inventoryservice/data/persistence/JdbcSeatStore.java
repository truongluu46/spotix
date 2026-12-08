package com.spotix.inventoryservice.data.persistence;

import com.spotix.inventoryservice.core.domain.SeatStatus;
import com.spotix.inventoryservice.core.domain.ShowSeat;
import com.spotix.inventoryservice.core.ports.SeatStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcSeatStore implements SeatStore {
    private final JdbcTemplate jdbc;

    public JdbcSeatStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ShowSeat> findByShowId(UUID showId) {
        return jdbc.query("""
                SELECT id, show_id, seat_code, price, currency, status, owner_booking_id, hold_expires_at, version
                FROM show_seats WHERE show_id = ? ORDER BY seat_code ASC, id ASC
                """, (rs, row) -> {
            var expiry = rs.getTimestamp("hold_expires_at");
            return new ShowSeat(rs.getObject("id", UUID.class), rs.getObject("show_id", UUID.class),
                    rs.getString("seat_code"), rs.getLong("price"), rs.getString("currency"),
                    SeatStatus.valueOf(rs.getString("status")), rs.getObject("owner_booking_id", UUID.class),
                    expiry == null ? null : expiry.toInstant(), rs.getLong("version"));
        }, showId);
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
}
