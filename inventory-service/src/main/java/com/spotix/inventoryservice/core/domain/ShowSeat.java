package com.spotix.inventoryservice.core.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ShowSeat(UUID id, UUID showId, String seatCode, long price, String currency,
                       SeatStatus status, UUID ownerBookingId, Instant holdExpiresAt, long version) {
    public ShowSeat {
        Objects.requireNonNull(id);
        Objects.requireNonNull(showId);
        Objects.requireNonNull(seatCode);
        Objects.requireNonNull(status);
        if (price <= 0 || !"VND".equals(currency) || version < 0) {
            throw new IllegalArgumentException("Invalid seat price, currency or version");
        }
        boolean validState = switch (status) {
            case AVAILABLE -> ownerBookingId == null && holdExpiresAt == null;
            case HELD -> ownerBookingId != null && holdExpiresAt != null;
            case SOLD -> ownerBookingId != null && holdExpiresAt == null;
        };
        if (!validState) {
            throw new IllegalArgumentException("Seat ownership and expiry do not match its status");
        }
    }

    public void requireHeldFor(Reservation reservation) {
        if (status != SeatStatus.HELD || !reservation.bookingId().equals(ownerBookingId)
                || !holdExpiresAt.equals(reservation.expiresAt())) {
            throw new IllegalStateException("Held seat does not match the reservation owner or deadline");
        }
    }

    @Override
    public String toString() {
        return "ShowSeat[id=" + id + ", status=" + status + "]";
    }
}
