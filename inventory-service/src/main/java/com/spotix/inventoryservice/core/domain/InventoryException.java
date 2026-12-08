package com.spotix.inventoryservice.core.domain;

public class InventoryException extends RuntimeException {
    public enum Code { INVALID_INPUT, NOT_FOUND, CONFLICT }

    private final Code code;

    public InventoryException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
