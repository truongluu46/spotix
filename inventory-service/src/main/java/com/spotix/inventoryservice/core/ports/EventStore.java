package com.spotix.inventoryservice.core.ports;

import com.spotix.inventoryservice.core.domain.Event;
import com.spotix.inventoryservice.core.domain.Page;
import com.spotix.inventoryservice.core.domain.PageRequest;
import java.util.Optional;
import java.util.UUID;

public interface EventStore {
    /** Only events with a PUBLISHED show, ordered by createdAt DESC, id DESC. */
    Page<Event> findPublished(PageRequest page);
    Optional<Event> findPublishedById(UUID id);
    boolean exists(UUID id);
    Event insert(UUID id, String title, String description, String venue);
}
