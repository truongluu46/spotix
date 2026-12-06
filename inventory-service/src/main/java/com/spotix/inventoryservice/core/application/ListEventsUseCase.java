package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.application.CatalogViews.EventView;
import com.spotix.inventoryservice.core.domain.Page;
import com.spotix.inventoryservice.core.domain.PageRequest;
import com.spotix.inventoryservice.core.ports.EventStore;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

public class ListEventsUseCase {
    private final EventStore events;

    public ListEventsUseCase(EventStore events) {
        this.events = events;
    }

    // Count and page content must observe the same snapshot when a show is published concurrently.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<EventView> execute(int page, int size) {
        var result = events.findPublished(new PageRequest(page, size));
        return new Page<>(result.items().stream().map(EventView::from).toList(),
                result.page(), result.size(), result.totalElements());
    }
}
