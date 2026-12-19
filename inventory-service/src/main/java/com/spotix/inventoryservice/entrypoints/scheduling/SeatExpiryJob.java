package com.spotix.inventoryservice.entrypoints.scheduling;

import com.spotix.inventoryservice.core.application.ExpireSeatUseCase;
import com.spotix.inventoryservice.core.ports.ReservationStore.DueHold;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "inventory.expiry.enabled", havingValue = "true", matchIfMissing = true)
public class SeatExpiryJob {
    private static final Logger log = LoggerFactory.getLogger(SeatExpiryJob.class);
    private final ExpireSeatUseCase expiry;
    private final int batchSize;
    private DueHold cursor;

    public SeatExpiryJob(ExpireSeatUseCase expiry, @Value("${inventory.expiry.batch-size}") int batchSize) {
        if (batchSize < 1) {
            throw new IllegalArgumentException("Expiry batch size must be positive");
        }
        this.expiry = expiry;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${inventory.expiry.delay-ms}")
    public void run() {
        var batch = expiry.findDueHolds(cursor, batchSize);
        for (var hold : batch) {
            try {
                expiry.execute(hold.bookingId());
            } catch (RuntimeException ex) {
                log.error("Could not expire seat for booking {}", hold.bookingId(), ex);
            }
        }
        // Advance past busy or failed rows too. Retry them on the next pass.
        cursor = batch.size() == batchSize ? batch.getLast() : null;
    }
}
