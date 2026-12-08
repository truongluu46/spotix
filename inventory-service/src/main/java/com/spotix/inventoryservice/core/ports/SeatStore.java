package com.spotix.inventoryservice.core.ports;

import com.spotix.inventoryservice.core.domain.ShowSeat;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SeatStore {
    /** Ordered by seatCode ASC, id ASC. Visibility of the show is checked by the use case. */
    List<ShowSeat> findByShowId(UUID showId);
    boolean existsForShow(UUID showId);
    void insertAll(List<ShowSeat> seats);
    Optional<ShowSeat> lockById(UUID id, UUID showId);
    void hold(UUID id, UUID showId, UUID bookingId, Instant expiresAt);
    boolean sell(UUID id, UUID showId, UUID bookingId);
    void release(UUID id, UUID showId, UUID bookingId);
}
