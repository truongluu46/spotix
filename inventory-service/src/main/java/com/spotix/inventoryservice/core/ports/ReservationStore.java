package com.spotix.inventoryservice.core.ports;

import com.spotix.inventoryservice.core.domain.Reservation;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ReservationStore {
    Optional<Reservation> findByBookingId(UUID bookingId);
    boolean insertIfAbsent(UUID bookingId, UUID showId, UUID seatId, ReservationStatus status, String reason);
    Optional<Reservation> lockByBookingId(UUID bookingId);
    Reservation updateOutcome(UUID bookingId, ReservationStatus status, Long amount, String currency,
                              Instant expiresAt, String reason);
}
