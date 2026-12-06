package com.spotix.inventoryservice.core.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Event(UUID id, String title, String description, String venue, Instant createdAt) {
    public Event {
        Objects.requireNonNull(id);
        Objects.requireNonNull(title);
        Objects.requireNonNull(description);
        Objects.requireNonNull(venue);
        Objects.requireNonNull(createdAt);
    }
}
