package com.spotix.inventoryservice.core.ports;

import com.spotix.inventoryservice.core.domain.Envelope;

public interface OutboxStore {
    void append(Envelope<?> event, String exchange, String routingKey);
}
