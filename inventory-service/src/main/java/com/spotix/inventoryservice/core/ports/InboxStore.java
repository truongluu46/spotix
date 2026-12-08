package com.spotix.inventoryservice.core.ports;

import java.util.UUID;

public interface InboxStore {
    boolean tryInsert(String consumerName, UUID eventId);
}
