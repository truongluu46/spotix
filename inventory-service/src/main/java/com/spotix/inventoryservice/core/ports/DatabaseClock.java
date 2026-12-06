package com.spotix.inventoryservice.core.ports;

import java.time.Instant;

public interface DatabaseClock {
    Instant now();
}
