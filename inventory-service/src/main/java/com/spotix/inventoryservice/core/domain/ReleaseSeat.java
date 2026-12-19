package com.spotix.inventoryservice.core.domain;

import java.util.Objects;
import java.util.UUID;

public record ReleaseSeat(UUID showId, UUID showSeatId) {
    public ReleaseSeat {
        Objects.requireNonNull(showId);
        Objects.requireNonNull(showSeatId);
    }
}
