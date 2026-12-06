package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.domain.Event;
import com.spotix.inventoryservice.core.domain.SeatStatus;
import com.spotix.inventoryservice.core.domain.Show;
import com.spotix.inventoryservice.core.domain.ShowSeat;
import com.spotix.inventoryservice.core.domain.ShowStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Public read models; internal ownership, reservation and version fields never enter these views. */
public final class CatalogViews {
    private CatalogViews() {}

    public record EventView(UUID id, String title, String description, String venue, Instant createdAt) {
        public static EventView from(Event event) {
            return new EventView(event.id(), event.title(), event.description(), event.venue(), event.createdAt());
        }
    }

    public record ShowView(UUID id, UUID eventId, Instant startsAt, Instant saleOpensAt,
                           Instant saleClosesAt, ShowStatus status) {
        public static ShowView from(Show show) {
            return new ShowView(show.id(), show.eventId(), show.startsAt(), show.saleOpensAt(),
                    show.saleClosesAt(), show.status());
        }
    }

    public record EventDetailsView(UUID id, String title, String description, String venue,
                                   Instant createdAt, List<ShowView> shows) {
        public EventDetailsView {
            shows = List.copyOf(shows);
        }

        public static EventDetailsView from(Event event, List<Show> shows) {
            return new EventDetailsView(event.id(), event.title(), event.description(), event.venue(),
                    event.createdAt(), shows.stream().map(ShowView::from).toList());
        }
    }

    public record SeatView(UUID id, String seatCode, long price, String currency, SeatStatus status) {
        public static SeatView from(ShowSeat seat) {
            return new SeatView(seat.id(), seat.seatCode(), seat.price(), seat.currency(), seat.status());
        }
    }

    public record SeatMapView(UUID showId, Instant serverTime, List<SeatView> seats) {
        public SeatMapView {
            seats = List.copyOf(seats);
        }
    }
}
