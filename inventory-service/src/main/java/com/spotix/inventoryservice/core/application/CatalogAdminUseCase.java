package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.domain.Event;
import com.spotix.inventoryservice.core.domain.InventoryException;
import com.spotix.inventoryservice.core.domain.SeatStatus;
import com.spotix.inventoryservice.core.domain.Show;
import com.spotix.inventoryservice.core.domain.ShowSeat;
import com.spotix.inventoryservice.core.domain.ShowStatus;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.EventStore;
import com.spotix.inventoryservice.core.ports.SeatStore;
import com.spotix.inventoryservice.core.ports.ShowStore;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static com.spotix.inventoryservice.core.domain.InventoryException.Code.*;

public class CatalogAdminUseCase {
    private final EventStore events;
    private final ShowStore shows;
    private final SeatStore seats;
    private final DatabaseClock clock;

    public CatalogAdminUseCase(EventStore events, ShowStore shows, SeatStore seats, DatabaseClock clock) {
        this.events = events;
        this.shows = shows;
        this.seats = seats;
        this.clock = clock;
    }

    public Event createEvent(String title, String description, String venue) {
        return events.insert(UUID.randomUUID(), title.strip(), description == null ? "" : description, venue.strip());
    }

    @Transactional
    public Show createShow(UUID eventId, Instant startsAt, Instant saleOpensAt, Instant saleClosesAt,
                           ShowStatus status) {
        if (status == ShowStatus.PUBLISHED) {
            throw new InventoryException(CONFLICT, "Add seats before publishing a show");
        }
        // Normalize to PostgreSQL timestamp precision before checking a strict time boundary.
        var starts = startsAt.truncatedTo(ChronoUnit.MICROS);
        var opens = saleOpensAt.truncatedTo(ChronoUnit.MICROS);
        var closes = saleClosesAt.truncatedTo(ChronoUnit.MICROS);
        if (!opens.isBefore(closes) || closes.isAfter(starts)) {
            throw new InventoryException(INVALID_INPUT, "Sale times must satisfy opens < closes <= starts");
        }
        if (!events.exists(eventId)) {
            throw new InventoryException(NOT_FOUND, "Event not found");
        }
        var show = new Show(UUID.randomUUID(), eventId, starts, opens, closes, status);
        shows.insert(show);
        return show;
    }

    @Transactional
    public int addSeats(UUID showId, List<NewSeat> entries) {
        var show = lockShow(showId);
        if (show.status() != ShowStatus.DRAFT || !clock.now().isBefore(show.saleOpensAt())) {
            throw new InventoryException(CONFLICT, "Seats can only be added to a draft before sales open");
        }
        var batch = entries.stream().map(entry -> new ShowSeat(UUID.randomUUID(), showId, entry.seatCode().strip(),
                entry.price(), "VND", SeatStatus.AVAILABLE, null, null, 0)).toList();
        try {
            seats.insertAll(batch);
        } catch (DuplicateKeyException exception) {
            throw new InventoryException(CONFLICT, "Seat codes must be unique within a show");
        }
        return batch.size();
    }

    @Transactional
    public Show publish(UUID showId) {
        var show = lockShow(showId);
        if (show.status() == ShowStatus.PUBLISHED) {
            return show;
        }
        if (show.status() != ShowStatus.DRAFT || !seats.existsForShow(showId)
                || !clock.now().isBefore(show.saleClosesAt())) {
            throw new InventoryException(CONFLICT, "Publishing requires a draft with seats before sales close");
        }
        return shows.publish(showId);
    }

    private Show lockShow(UUID id) {
        return shows.lockForUpdate(id).orElseThrow(() -> new InventoryException(NOT_FOUND, "Show not found"));
    }

    public record NewSeat(String seatCode, long price) {}
}
