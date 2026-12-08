package com.spotix.inventoryservice.entrypoints.http;

import com.spotix.inventoryservice.core.application.CatalogAdminUseCase;
import com.spotix.inventoryservice.core.application.CatalogAdminUseCase.NewSeat;
import com.spotix.inventoryservice.core.application.CatalogViews.ShowView;
import com.spotix.inventoryservice.core.domain.ShowStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
public class AdminCatalogController {
    private final CatalogAdminUseCase catalog;

    public AdminCatalogController(CatalogAdminUseCase catalog) {
        this.catalog = catalog;
    }

    @PostMapping("/events")
    public ResponseEntity<CreatedEvent> createEvent(@Valid @RequestBody CreateEvent request) {
        var event = catalog.createEvent(request.title(), request.description(), request.venue());
        return ResponseEntity.created(URI.create("/api/events/" + event.id()))
                .body(new CreatedEvent(event.id(), event.title(), event.description(), event.venue()));
    }

    @PostMapping("/events/{eventId}/shows")
    @ResponseStatus(HttpStatus.CREATED)
    public ShowView createShow(@PathVariable UUID eventId, @Valid @RequestBody CreateShow request) {
        return ShowView.from(catalog.createShow(eventId, request.startsAt(), request.saleOpensAt(),
                request.saleClosesAt(), request.status() == null ? ShowStatus.DRAFT : request.status()));
    }

    @PostMapping("/shows/{showId}/seats")
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedSeats addSeats(@PathVariable UUID showId, @Valid @RequestBody AddSeats request) {
        var seats = request.seats().stream().map(entry -> new NewSeat(entry.seatCode(), entry.price())).toList();
        return new CreatedSeats(catalog.addSeats(showId, seats));
    }

    @PostMapping("/shows/{showId}/publish")
    public ShowView publish(@PathVariable UUID showId) {
        return ShowView.from(catalog.publish(showId));
    }

    public record CreateEvent(@NotBlank @Size(max = 200) String title, @Size(max = 10000) String description,
                              @NotBlank @Size(max = 200) String venue) {}
    public record CreatedEvent(UUID id, String title, String description, String venue) {}
    public record CreateShow(@NotNull Instant startsAt, @NotNull Instant saleOpensAt, @NotNull Instant saleClosesAt,
                             ShowStatus status) {}
    public record AddSeats(@NotNull @Size(min = 1, max = 1000) List<@NotNull @Valid SeatEntry> seats) {}
    public record SeatEntry(@NotBlank @Size(max = 20) String seatCode, @NotNull @Positive Long price) {}
    public record CreatedSeats(int count) {}
}
