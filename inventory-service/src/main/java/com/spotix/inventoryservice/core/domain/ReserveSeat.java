package com.spotix.inventoryservice.core.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ReserveSeat(UUID showId, UUID showSeatId, Instant commandExpiresAt) {
    public ReserveSeat {
        Objects.requireNonNull(showId);
        Objects.requireNonNull(showSeatId);
        Objects.requireNonNull(commandExpiresAt);
    }
}
