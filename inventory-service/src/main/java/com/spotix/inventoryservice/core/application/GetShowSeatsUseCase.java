package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.application.CatalogViews.SeatMapView;
import com.spotix.inventoryservice.core.application.CatalogViews.SeatView;
import com.spotix.inventoryservice.core.domain.InventoryException;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.SeatStore;
import com.spotix.inventoryservice.core.ports.ShowStore;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

public class GetShowSeatsUseCase {
    private final ShowStore shows;
    private final SeatStore seats;
    private final DatabaseClock clock;

    public GetShowSeatsUseCase(ShowStore shows, SeatStore seats, DatabaseClock clock) {
        this.shows = shows;
        this.seats = seats;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SeatMapView execute(UUID showId) {
        shows.findPublishedById(showId).orElseThrow(() ->
                new InventoryException(InventoryException.Code.NOT_FOUND, "Show not found"));
        var publicSeats = seats.findByShowId(showId).stream().map(SeatView::from).toList();
        return new SeatMapView(showId, clock.now(), publicSeats);
    }
}
