package com.spotix.inventoryservice.core.domain;

import java.util.Objects;
import java.util.UUID;

public record ConfirmSeat(UUID showId, UUID showSeatId) {
    public ConfirmSeat {
        Objects.requireNonNull(showId);
        Objects.requireNonNull(showSeatId);
    }
}
