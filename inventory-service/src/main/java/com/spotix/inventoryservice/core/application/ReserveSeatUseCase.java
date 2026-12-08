package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.domain.Envelope;
import com.spotix.inventoryservice.core.domain.Reservation;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import com.spotix.inventoryservice.core.domain.ReserveSeat;
import com.spotix.inventoryservice.core.domain.SeatStatus;
import com.spotix.inventoryservice.core.domain.ShowStatus;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.InboxStore;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import com.spotix.inventoryservice.core.ports.SeatStore;
import com.spotix.inventoryservice.core.ports.ShowStore;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public class ReserveSeatUseCase {
    private final InboxStore inbox;
    private final ReservationStore reservations;
    private final ShowStore shows;
    private final SeatStore seats;
    private final DatabaseClock clock;
    private final SeatOutcomes outcomes;
    private final long holdSeconds;

    public ReserveSeatUseCase(InboxStore inbox, ReservationStore reservations, ShowStore shows, SeatStore seats,
                              DatabaseClock clock, SeatOutcomes outcomes, long holdSeconds) {
        if (holdSeconds <= 0) {
            throw new IllegalArgumentException("Hold duration must be positive");
        }
        this.inbox = inbox;
        this.reservations = reservations;
        this.shows = shows;
        this.seats = seats;
        this.clock = clock;
        this.outcomes = outcomes;
        this.holdSeconds = holdSeconds;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void execute(Envelope<ReserveSeat> envelope) {
        envelope.requireType("ReserveSeat");
        if (!inbox.tryInsert(SeatOutcomes.COMMAND_CONSUMER, envelope.eventId())) {
            return;
        }
        var command = envelope.payload();
        var bookingId = envelope.bookingId();
        var inserted = reservations.insertIfAbsent(bookingId, command.showId(), command.showSeatId(),
                ReservationStatus.REJECTED, "INITIALIZING");
        var reservation = reservations.lockByBookingId(bookingId)
                .orElseThrow(() -> new IllegalStateException("Reservation disappeared after insert"));
        reservation.requireIdentity(command.showId(), command.showSeatId());
        if (!inserted) {
            outcomes.stored(reservation, envelope.eventId(), clock.now());
            return;
        }

        var show = shows.lockShared(command.showId()).orElse(null);
        if (show == null) {
            reject(envelope, "SHOW_NOT_FOUND", clock.now());
            return;
        }
        var seat = seats.lockById(command.showSeatId(), command.showId()).orElse(null);
        var now = clock.now();
        if (!now.isBefore(command.commandExpiresAt())) {
            reject(envelope, "COMMAND_EXPIRED", now);
        } else if (show.status() != ShowStatus.PUBLISHED || now.isBefore(show.saleOpensAt())
                || !now.isBefore(show.saleClosesAt())) {
            reject(envelope, "SALE_NOT_OPEN", now);
        } else if (seat == null) {
            reject(envelope, "SEAT_NOT_FOUND", now);
        } else if (seat.status() != SeatStatus.AVAILABLE) {
            reject(envelope, "SEAT_UNAVAILABLE", now);
        } else {
            var expiresAt = now.plusSeconds(holdSeconds);
            seats.hold(seat.id(), show.id(), bookingId, expiresAt);
            var held = reservations.updateOutcome(bookingId, ReservationStatus.HELD, seat.price(), seat.currency(),
                    expiresAt, null);
            outcomes.stored(held, envelope.eventId(), now);
        }
    }

    private void reject(Envelope<ReserveSeat> command, String reason, Instant now) {
        Reservation rejected = reservations.updateOutcome(command.bookingId(), ReservationStatus.REJECTED,
                null, null, null, reason);
        outcomes.stored(rejected, command.eventId(), now);
    }
}
