package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.domain.Envelope;
import com.spotix.inventoryservice.core.domain.Reservation;
import com.spotix.inventoryservice.core.ports.OutboxStore;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class SeatOutcomes {
    static final String COMMAND_CONSUMER = "inventory-commands-v1";

    private final OutboxStore outbox;

    public SeatOutcomes(OutboxStore outbox) {
        this.outbox = outbox;
    }

    void stored(Reservation reservation, UUID cause, Instant time) {
        switch (reservation.status()) {
            case HELD -> append(reservation, cause, time, "SeatReserved", "seat.reserved",
                    Map.of("amount", reservation.amount(), "currency", reservation.currency(),
                            "holdExpiresAt", reservation.expiresAt()));
            case SOLD -> sold(reservation, cause, time);
            case REJECTED -> append(reservation, cause, time, "SeatRejected", "seat.rejected",
                    Map.of("reason", reservation.reason() == null ? "REJECTED" : reservation.reason()));
            case EXPIRED -> expired(reservation, cause, time);
            case RELEASED -> released(reservation, cause, time, "ALREADY_RELEASED");
        }
    }

    void sold(Reservation reservation, UUID cause, Instant time) {
        append(reservation, cause, time, "SeatSold", "seat.sold",
                Map.of("amount", reservation.amount(), "currency", reservation.currency()));
    }

    void released(Reservation reservation, UUID cause, Instant time, String outcome) {
        append(reservation, cause, time, "SeatReleased", "seat.released",
                Map.of("reservationStatus", reservation.status(), "outcome", outcome));
    }

    void expired(Reservation reservation, UUID cause, Instant time) {
        append(reservation, cause, time, "SeatExpired", "seat.expired",
                Map.of("reservationStatus", reservation.status()));
    }

    void confirmationRejected(Reservation reservation, UUID cause, Instant time) {
        var reason = reservation.reason();
        if (reason == null) {
            reason = switch (reservation.status()) {
                case EXPIRED -> "HOLD_EXPIRED";
                case RELEASED -> "RESERVATION_RELEASED";
                case REJECTED -> "RESERVATION_REJECTED";
                default -> throw new IllegalStateException("Cannot reject a confirmation with this reservation status");
            };
        }
        append(reservation, cause, time, "SeatConfirmationRejected", "seat.confirm-rejected",
                Map.of("reservationStatus", reservation.status(), "reason", reason));
    }

    private void append(Reservation reservation, UUID cause, Instant time, String type, String routingKey,
                        Map<String, Object> details) {
        var payload = new HashMap<>(details);
        payload.put("showId", reservation.showId());
        payload.put("showSeatId", reservation.showSeatId());
        var event = new Envelope<>(UUID.randomUUID(), type, 1, time, reservation.bookingId(), cause,
                reservation.bookingId(), Map.copyOf(payload));
        outbox.append(event, "spotix.events", routingKey);
    }
}
