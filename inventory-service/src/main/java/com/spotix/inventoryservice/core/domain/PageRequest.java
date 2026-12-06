package com.spotix.inventoryservice.core.domain;

public record PageRequest(int page, int size) {
    public PageRequest {
        if (page < 0 || size < 1 || size > 100) {
            throw new InventoryException(InventoryException.Code.INVALID_INPUT,
                    "page must be non-negative and size must be between 1 and 100");
        }
    }

    public long offset() {
        return (long) page * size;
    }
}
