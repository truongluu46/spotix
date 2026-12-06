package com.spotix.inventoryservice.core.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Show(UUID id, UUID eventId, Instant startsAt, Instant saleOpensAt,
                   Instant saleClosesAt, ShowStatus status) {
    public Show {
        Objects.requireNonNull(id);
        Objects.requireNonNull(eventId);
        Objects.requireNonNull(startsAt);
        Objects.requireNonNull(saleOpensAt);
        Objects.requireNonNull(saleClosesAt);
        Objects.requireNonNull(status);
        if (!saleOpensAt.isBefore(saleClosesAt) || saleClosesAt.isAfter(startsAt)) {
            throw new IllegalArgumentException("Sale times must satisfy opens < closes <= starts");
        }
    }
}
