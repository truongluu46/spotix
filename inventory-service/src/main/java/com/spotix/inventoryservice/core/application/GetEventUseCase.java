package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.application.CatalogViews.EventDetailsView;
import com.spotix.inventoryservice.core.domain.InventoryException;
import com.spotix.inventoryservice.core.ports.EventStore;
import com.spotix.inventoryservice.core.ports.ShowStore;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

public class GetEventUseCase {
    private final EventStore events;
    private final ShowStore shows;

    public GetEventUseCase(EventStore events, ShowStore shows) {
        this.events = events;
        this.shows = shows;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EventDetailsView execute(UUID eventId) {
        var event = events.findPublishedById(eventId).orElseThrow(() ->
                new InventoryException(InventoryException.Code.NOT_FOUND, "Event not found"));
        return EventDetailsView.from(event, shows.findPublishedByEventId(eventId));
    }
}
