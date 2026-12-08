package com.spotix.inventoryservice.entrypoints.http;

import com.spotix.inventoryservice.core.domain.InventoryException;
import com.spotix.inventoryservice.entrypoints.http.dto.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import java.util.Map;
import java.util.LinkedHashMap;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(InventoryException.class)
    ResponseEntity<ApiError> inventory(InventoryException ex, HttpServletRequest request) {
        int status = switch (ex.code()) {
            case INVALID_INPUT -> 400;
            case NOT_FOUND -> 404;
            case CONFLICT -> 409;
        };
        return error(status, ex.code().name(), ex.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> invalidParameter(HttpServletRequest request) {
        return error(400, "INVALID_INPUT", "Invalid path or query parameter", request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> invalidBody(HttpServletRequest request) {
        return error(400, "INVALID_INPUT", "Invalid request body", request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidFields(MethodArgumentNotValidException exception, HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors()
                .forEach(field -> fields.putIfAbsent(field.getField(), field.getDefaultMessage()));
        return ResponseEntity.badRequest().body(new ApiError("INVALID_INPUT", "Invalid request body",
                (String) request.getAttribute(RequestIdFilter.ATTRIBUTE), fields));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ApiError> storage(RuntimeException ex, HttpServletRequest request) {
        LOG.error("Database operation failed; requestId={}", request.getAttribute(RequestIdFilter.ATTRIBUTE), ex);
        return error(503, "SERVICE_UNAVAILABLE", "Storage is temporarily unavailable", request);
    }

    private ResponseEntity<ApiError> error(int status, String code, String message, HttpServletRequest request) {
        return ResponseEntity.status(status).body(new ApiError(code, message,
                (String) request.getAttribute(RequestIdFilter.ATTRIBUTE), Map.of()));
    }
}
