package com.spotix.inventoryservice.configuration;

import com.spotix.inventoryservice.core.application.GetEventUseCase;
import com.spotix.inventoryservice.core.application.CatalogAdminUseCase;
import com.spotix.inventoryservice.core.application.GetShowSeatsUseCase;
import com.spotix.inventoryservice.core.application.ListEventsUseCase;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.EventStore;
import com.spotix.inventoryservice.core.ports.SeatStore;
import com.spotix.inventoryservice.core.ports.ShowStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ApplicationConfiguration {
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
