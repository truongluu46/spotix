package com.spotix.inventoryservice.entrypoints.http;

import com.spotix.inventoryservice.core.application.CatalogViews.EventDetailsView;
import com.spotix.inventoryservice.core.application.CatalogViews.EventView;
import com.spotix.inventoryservice.core.application.CatalogViews.SeatMapView;
import com.spotix.inventoryservice.core.application.GetEventUseCase;
import com.spotix.inventoryservice.core.application.GetShowSeatsUseCase;
import com.spotix.inventoryservice.core.application.ListEventsUseCase;
import com.spotix.inventoryservice.core.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

@RestController
public class CatalogController {
    private final ListEventsUseCase listEvents;
    private final GetEventUseCase getEvent;
    private final GetShowSeatsUseCase getSeats;

    public CatalogController(ListEventsUseCase listEvents, GetEventUseCase getEvent, GetShowSeatsUseCase getSeats) {
        this.listEvents = listEvents;
        this.getEvent = getEvent;
        this.getSeats = getSeats;
    }

    @GetMapping("/api/events")
    public Page<EventView> events(@RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size) {
        return listEvents.execute(page, size);
    }

    @GetMapping("/api/events/{eventId}")
    public EventDetailsView event(@PathVariable UUID eventId) {
        return getEvent.execute(eventId);
    }

    @GetMapping("/api/shows/{showId}/seats")
    public SeatMapView seats(@PathVariable UUID showId) {
        return getSeats.execute(showId);
    }
}
