package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.domain.Reservation;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import com.spotix.inventoryservice.core.ports.SeatStore;

import java.util.Optional;

/** Shared transitions inside the caller's transaction. Always lock the reservation before the seat. */
public class SeatHolds {
    private final ReservationStore reservations;
    private final SeatStore seats;

    public SeatHolds(ReservationStore reservations, SeatStore seats) {
        this.reservations = reservations;
        this.seats = seats;
    }

    void lock(Reservation hold) {
        var seat = seats.lockById(hold.showSeatId(), hold.showId())
                .orElseThrow(() -> new IllegalStateException("Held reservation has no seat"));
        seat.requireHeldFor(hold);
    }

    Optional<Reservation> trySell(Reservation hold) {
        if (!seats.sell(hold.showSeatId(), hold.showId(), hold.bookingId())) {
            return Optional.empty();
        }
        return Optional.of(finish(hold, ReservationStatus.SOLD, null));
    }

    Reservation release(Reservation hold) {
        seats.release(hold.showSeatId(), hold.showId(), hold.bookingId());
        return finish(hold, ReservationStatus.RELEASED, null);
    }

    Reservation expire(Reservation hold) {
        seats.release(hold.showSeatId(), hold.showId(), hold.bookingId());
        return finish(hold, ReservationStatus.EXPIRED, "HOLD_EXPIRED");
    }

    private Reservation finish(Reservation hold, ReservationStatus status, String reason) {
        return reservations.updateOutcome(hold.bookingId(), status, hold.amount(), hold.currency(),
                hold.expiresAt(), reason);
    }
}
