package com.spotix.inventoryservice.core.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Envelope<T>(UUID eventId, String type, int schemaVersion, Instant occurredAt, UUID correlationId,
                          UUID causationId, UUID bookingId, T payload) {
    public Envelope {
        Objects.requireNonNull(eventId);
        Objects.requireNonNull(type);
        Objects.requireNonNull(occurredAt);
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(payload);
        if (schemaVersion != 1 || !bookingId.equals(correlationId)) {
            throw new IllegalArgumentException("Unsupported schema version or invalid booking correlation");
        }
    }

    public void requireType(String expected) {
        if (!expected.equals(type)) {
            throw new IllegalArgumentException("Expected " + expected + " but received " + type);
        }
    }
}
