package com.spotix.inventoryservice.core.application;

import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import com.spotix.inventoryservice.core.ports.ReservationStore.DueHold;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

public class ExpireSeatUseCase {
    private final ReservationStore reservations;
    private final SeatHolds holds;
    private final DatabaseClock clock;
    private final SeatOutcomes outcomes;

    public ExpireSeatUseCase(ReservationStore reservations, SeatHolds holds, DatabaseClock clock, SeatOutcomes outcomes) {
        this.reservations = reservations;
        this.holds = holds;
        this.clock = clock;
        this.outcomes = outcomes;
    }

    public List<DueHold> findDueHolds(DueHold after, int limit) {
        return reservations.findDueHolds(after, limit);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public void execute(UUID bookingId) {
        // A confirmation, release or another worker may have won since the scan.
        var hold = reservations.lockDueHold(bookingId).orElse(null);
        if (hold == null) {
            return;
        }
        holds.lock(hold);
        var now = clock.now();
        if (!now.isBefore(hold.expiresAt())) {
            outcomes.expired(holds.expire(hold), null, now);
        }
    }
}
