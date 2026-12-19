package com.spotix.inventoryservice.core.ports;

import com.spotix.inventoryservice.core.domain.Reservation;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReservationStore {
    Optional<Reservation> findByBookingId(UUID bookingId);
    boolean insertIfAbsent(UUID bookingId, UUID showId, UUID seatId, ReservationStatus status, String reason);
    Optional<Reservation> lockByBookingId(UUID bookingId);
    record DueHold(UUID bookingId, Instant expiresAt) {}
    /** Oldest first. A null cursor starts a new pass over all due holds. */
    List<DueHold> findDueHolds(DueHold after, int limit);
    /** Skip a busy reservation or one that is no longer due. */
    Optional<Reservation> lockDueHold(UUID bookingId);
    Reservation updateOutcome(UUID bookingId, ReservationStatus status, Long amount, String currency,
                              Instant expiresAt, String reason);
}
