package com.spotix.inventoryservice.core.ports;

import com.spotix.inventoryservice.core.domain.Show;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShowStore {
    /** PUBLISHED shows ordered by startsAt ASC, id ASC. */
    List<Show> findPublishedByEventId(UUID eventId);
    Optional<Show> findPublishedById(UUID id);
    void insert(Show show);
    Optional<Show> lockForUpdate(UUID id);
    Optional<Show> lockShared(UUID id);
    Show publish(UUID id);
}
