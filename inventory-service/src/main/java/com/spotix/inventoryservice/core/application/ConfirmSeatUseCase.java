package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.domain.ConfirmSeat;
import com.spotix.inventoryservice.core.domain.Envelope;
import com.spotix.inventoryservice.core.domain.Reservation;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import com.spotix.inventoryservice.core.domain.ShowSeat;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.InboxStore;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import com.spotix.inventoryservice.core.ports.SeatStore;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

public class ConfirmSeatUseCase {
    private final InboxStore inbox;
    private final ReservationStore reservations;
    private final SeatStore seats;
    private final DatabaseClock clock;
    private final SeatOutcomes outcomes;

    public ConfirmSeatUseCase(InboxStore inbox, ReservationStore reservations, SeatStore seats,
                              DatabaseClock clock, SeatOutcomes outcomes) {
        this.inbox = inbox;
        this.reservations = reservations;
        this.seats = seats;
        this.clock = clock;
        this.outcomes = outcomes;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void execute(Envelope<ConfirmSeat> envelope) {
        envelope.requireType("ConfirmSeat");
        UUID cause = envelope.eventId();
        if (!inbox.tryInsert(SeatOutcomes.COMMAND_CONSUMER, cause)) {
            return;
        }
        var reservation = reservations.lockByBookingId(envelope.bookingId())
                .orElseThrow(() -> new IllegalStateException("Cannot confirm a missing reservation"));
        reservation.requireIdentity(envelope.payload().showId(), envelope.payload().showSeatId());
        switch (reservation.status()) {
            case SOLD -> outcomes.sold(reservation, cause, clock.now());
            case RELEASED, REJECTED, EXPIRED -> outcomes.confirmationRejected(reservation, cause, clock.now());
            case HELD -> confirmHeld(reservation, cause);
        }
    }

    private void confirmHeld(Reservation reservation, UUID cause) {
        var seat = lockHeldSeat(reservation);
        var now = clock.now();
        if (!now.isBefore(reservation.expiresAt())) {
            expire(reservation, seat, cause, now);
            return;
        }
        if (seats.sell(seat.id(), seat.showId(), reservation.bookingId())) {
            var sold = reservations.updateOutcome(reservation.bookingId(), ReservationStatus.SOLD,
                    reservation.amount(), reservation.currency(), reservation.expiresAt(), null);
            outcomes.sold(sold, cause, now);
            return;
        }
        // The guarded UPDATE may have crossed the deadline while both rows were locked.
        var stillHeld = lockHeldSeat(reservation);
        var afterUpdate = clock.now();
        if (afterUpdate.isBefore(reservation.expiresAt())) {
            throw new IllegalStateException("Locked and unexpired seat could not be sold");
        }
        expire(reservation, stillHeld, cause, afterUpdate);
    }

    private ShowSeat lockHeldSeat(Reservation reservation) {
        var seat = seats.lockById(reservation.showSeatId(), reservation.showId())
                .orElseThrow(() -> new IllegalStateException("Held reservation has no seat"));
        seat.requireHeldFor(reservation);
        return seat;
    }

    private void expire(Reservation reservation, ShowSeat seat, UUID cause, Instant now) {
        seats.release(seat.id(), seat.showId(), reservation.bookingId());
        var expired = reservations.updateOutcome(reservation.bookingId(), ReservationStatus.EXPIRED,
                reservation.amount(), reservation.currency(), reservation.expiresAt(), "HOLD_EXPIRED");
        outcomes.expired(expired, cause, now);
        outcomes.confirmationRejected(expired, cause, now);
    }
}
