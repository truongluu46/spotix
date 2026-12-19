package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.domain.Envelope;
import com.spotix.inventoryservice.core.domain.ReleaseSeat;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.InboxStore;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

public class ReleaseSeatUseCase {
    private final InboxStore inbox;
    private final ReservationStore reservations;
    private final SeatHolds holds;
    private final DatabaseClock clock;
    private final SeatOutcomes outcomes;

    public ReleaseSeatUseCase(InboxStore inbox, ReservationStore reservations, SeatHolds holds,
                              DatabaseClock clock, SeatOutcomes outcomes) {
        this.inbox = inbox;
        this.reservations = reservations;
        this.holds = holds;
        this.clock = clock;
        this.outcomes = outcomes;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void execute(Envelope<ReleaseSeat> envelope) {
        envelope.requireType("ReleaseSeat");
        if (!inbox.tryInsert(SeatOutcomes.COMMAND_CONSUMER, envelope.eventId())) {
            return;
        }
        var command = envelope.payload();
        var bookingId = envelope.bookingId();
        // Compete with ReserveSeat on the same booking key, even if no seat exists yet.
        boolean inserted = reservations.insertIfAbsent(bookingId, command.showId(), command.showSeatId(),
                ReservationStatus.RELEASED, "RELEASE_BEFORE_RESERVE");
        var reservation = reservations.lockByBookingId(bookingId)
                .orElseThrow(() -> new IllegalStateException("Reservation disappeared after insert"));
        reservation.requireIdentity(command.showId(), command.showSeatId());

        if (reservation.status() == ReservationStatus.HELD) {
            holds.lock(reservation);
            var released = holds.release(reservation);
            outcomes.released(released, envelope.eventId(), clock.now(), "RELEASED");
        } else {
            var outcome = inserted ? "RELEASE_BEFORE_RESERVE" : "ALREADY_" + reservation.status();
            outcomes.released(reservation, envelope.eventId(), clock.now(), outcome);
        }
    }
}
