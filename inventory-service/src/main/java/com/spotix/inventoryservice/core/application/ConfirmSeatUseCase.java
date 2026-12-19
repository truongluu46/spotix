package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.domain.ConfirmSeat;
import com.spotix.inventoryservice.core.domain.Envelope;
import com.spotix.inventoryservice.core.domain.Reservation;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.InboxStore;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

public class ConfirmSeatUseCase {
    private final InboxStore inbox;
    private final ReservationStore reservations;
    private final SeatHolds holds;
    private final DatabaseClock clock;
    private final SeatOutcomes outcomes;

    public ConfirmSeatUseCase(InboxStore inbox, ReservationStore reservations, SeatHolds holds,
                              DatabaseClock clock, SeatOutcomes outcomes) {
        this.inbox = inbox;
        this.reservations = reservations;
        this.holds = holds;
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
        holds.lock(reservation);
        var now = clock.now();
        if (!now.isBefore(reservation.expiresAt())) {
            expire(reservation, cause, now);
            return;
        }
        var sold = holds.trySell(reservation);
        if (sold.isPresent()) {
            outcomes.sold(sold.get(), cause, now);
            return;
        }
        // The guarded UPDATE may have crossed the deadline while both rows were locked.
        holds.lock(reservation);
        var afterUpdate = clock.now();
        if (afterUpdate.isBefore(reservation.expiresAt())) {
            throw new IllegalStateException("Locked and unexpired seat could not be sold");
        }
        expire(reservation, cause, afterUpdate);
    }

    private void expire(Reservation reservation, UUID cause, Instant now) {
        var expired = holds.expire(reservation);
        outcomes.expired(expired, cause, now);
        outcomes.confirmationRejected(expired, cause, now);
    }
}
