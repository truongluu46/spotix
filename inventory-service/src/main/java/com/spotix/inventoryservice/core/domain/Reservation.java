package com.spotix.inventoryservice.core.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Reservation(UUID bookingId, UUID showId, UUID showSeatId, ReservationStatus status,
                          Long amount, String currency, Instant expiresAt, String reason,
                          Instant createdAt, Instant updatedAt) {
    public Reservation {
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(showId);
        Objects.requireNonNull(showSeatId);
        Objects.requireNonNull(status);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(updatedAt);
        if ((amount != null && amount <= 0) || (currency != null && !"VND".equals(currency))) {
            throw new IllegalArgumentException("Invalid reservation price or currency");
        }
        if ((status == ReservationStatus.HELD || status == ReservationStatus.SOLD)
                && (amount == null || currency == null || expiresAt == null)) {
            throw new IllegalArgumentException("Held and sold reservations require a price snapshot and expiry");
        }
    }

    public void requireIdentity(UUID expectedShowId, UUID expectedSeatId) {
        if (!showId.equals(expectedShowId) || !showSeatId.equals(expectedSeatId)) {
            throw new IllegalArgumentException("Command show and seat do not match the reservation");
        }
    }
}
