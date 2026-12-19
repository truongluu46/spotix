package com.spotix.inventoryservice.configuration;

import com.spotix.inventoryservice.core.application.CatalogAdminUseCase;
import com.spotix.inventoryservice.core.application.ConfirmSeatUseCase;
import com.spotix.inventoryservice.core.application.ExpireSeatUseCase;
import com.spotix.inventoryservice.core.application.GetEventUseCase;
import com.spotix.inventoryservice.core.application.GetShowSeatsUseCase;
import com.spotix.inventoryservice.core.application.ListEventsUseCase;
import com.spotix.inventoryservice.core.application.ReleaseSeatUseCase;
import com.spotix.inventoryservice.core.application.ReserveSeatUseCase;
import com.spotix.inventoryservice.core.application.SeatHolds;
import com.spotix.inventoryservice.core.application.SeatOutcomes;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.EventStore;
import com.spotix.inventoryservice.core.ports.InboxStore;
import com.spotix.inventoryservice.core.ports.OutboxStore;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import com.spotix.inventoryservice.core.ports.SeatStore;
import com.spotix.inventoryservice.core.ports.ShowStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class ApplicationConfiguration {
    @Bean
    SeatHolds seatHolds(ReservationStore reservations, SeatStore seats) {
        return new SeatHolds(reservations, seats);
    }

    @Bean
    SeatOutcomes seatOutcomes(OutboxStore outbox) {
        return new SeatOutcomes(outbox);
    }

    @Bean
    ReserveSeatUseCase reserveSeatUseCase(InboxStore inbox, ReservationStore reservations, ShowStore shows,
                                          SeatStore seats, DatabaseClock clock, SeatOutcomes outcomes,
                                          @Value("${inventory.hold-duration-seconds}") long holdSeconds) {
        return new ReserveSeatUseCase(inbox, reservations, shows, seats, clock, outcomes, holdSeconds);
    }

    @Bean
    ConfirmSeatUseCase confirmSeatUseCase(InboxStore inbox, ReservationStore reservations, SeatHolds holds,
                                          DatabaseClock clock, SeatOutcomes outcomes) {
        return new ConfirmSeatUseCase(inbox, reservations, holds, clock, outcomes);
    }

    @Bean
    ReleaseSeatUseCase releaseSeatUseCase(InboxStore inbox, ReservationStore reservations, SeatHolds holds,
                                          DatabaseClock clock, SeatOutcomes outcomes) {
        return new ReleaseSeatUseCase(inbox, reservations, holds, clock, outcomes);
    }

    @Bean
    ExpireSeatUseCase expireSeatUseCase(ReservationStore reservations, SeatHolds holds, DatabaseClock clock,
                                       SeatOutcomes outcomes) {
        return new ExpireSeatUseCase(reservations, holds, clock, outcomes);
    }

    @Bean
    CatalogAdminUseCase catalogAdminUseCase(EventStore events, ShowStore shows, SeatStore seats, DatabaseClock clock) {
        return new CatalogAdminUseCase(events, shows, seats, clock);
    }

    @Bean
    ListEventsUseCase listEventsUseCase(EventStore events) {
        return new ListEventsUseCase(events);
    }

    @Bean
    GetEventUseCase getEventUseCase(EventStore events, ShowStore shows) {
        return new GetEventUseCase(events, shows);
    }

    @Bean
    GetShowSeatsUseCase getShowSeatsUseCase(ShowStore shows, SeatStore seats, DatabaseClock clock) {
        return new GetShowSeatsUseCase(shows, seats, clock);
    }
}
