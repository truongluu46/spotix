package com.spotix.inventoryservice;

import com.spotix.inventoryservice.core.domain.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

class DomainTests {
    @Test
    void paginationRejectsInvalidBoundsAndDoesNotOverflowOffset() {
        assertThatThrownBy(() -> new PageRequest(-1, 20)).isInstanceOf(InventoryException.class);
        assertThatThrownBy(() -> new PageRequest(0, 0)).isInstanceOf(InventoryException.class);
        assertThatThrownBy(() -> new PageRequest(0, 101)).isInstanceOf(InventoryException.class);
        assertThat(new PageRequest(Integer.MAX_VALUE, 100).offset()).isEqualTo(214748364700L);
    }

    @Test
    void showRejectsReversedSaleWindow() {
        var now = Instant.now();
        assertThatThrownBy(() -> new Show(UUID.randomUUID(), UUID.randomUUID(), now.plusSeconds(60),
                now, now, ShowStatus.DRAFT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Show(UUID.randomUUID(), UUID.randomUUID(), now,
                now.minusSeconds(60), now.plusSeconds(1), ShowStatus.PUBLISHED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void seatOwnershipMustMatchStatus() {
        var id = UUID.randomUUID();
        var show = UUID.randomUUID();
        var owner = UUID.randomUUID();
        assertThatThrownBy(() -> new ShowSeat(id, show, "A1", 100000, "VND",
                SeatStatus.HELD, null, Instant.now(), 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ShowSeat(id, show, "A1", 100000, "VND",
                SeatStatus.AVAILABLE, owner, null, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ShowSeat(id, show, "A1", 100000, "VND",
                SeatStatus.SOLD, owner, Instant.now(), 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void heldReservationsRequireSnapshotButReleaseTombstonesDoNot() {
        var now = Instant.now();
        assertThatCode(() -> new Reservation(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ReservationStatus.RELEASED, null, null, null, "RELEASE_BEFORE_RESERVE", now, now))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> new Reservation(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                ReservationStatus.HELD, null, null, null, null, now, now))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
