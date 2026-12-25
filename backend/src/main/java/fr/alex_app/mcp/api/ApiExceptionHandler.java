package fr.alex_app.mcp.api;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(NotImplementedException.class)
    ResponseEntity<Map<String, String>> notImplemented(NotImplementedException e) {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(Map.of(
                "error", "NOT_IMPLEMENTED",
                "operation", e.getMessage(),
                "message", "This operation is part of the served contracts but not implemented yet."));
    }
}
