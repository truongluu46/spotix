package com.spotix.inventoryservice.core.ports;

import com.spotix.inventoryservice.core.domain.Reservation;
import java.util.Optional;
import java.util.UUID;

public interface ReservationStore {
    Optional<Reservation> findByBookingId(UUID bookingId);
}
