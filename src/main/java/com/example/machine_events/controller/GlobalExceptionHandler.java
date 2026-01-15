package com.example.machine_events.controller;

import com.example.machine_events.dto.ErrorResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Global exception handler for consistent error responses.
 * 
 * WHY @RestControllerAdvice?
 * - Catches exceptions from all controllers in one place
 * - Returns JSON error responses (not HTML error pages)
 * - Centralizes error handling logic
 * 
 * DESIGN PRINCIPLES:
 * 1. Never expose stack traces to clients (security)
 * 2. Always log full exception details (debugging)
 * 3. Return appropriate HTTP status codes
 * 4. Provide helpful error messages
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    
    /**
     * Handles bean validation errors (@Valid failures).
     * 
     * Triggered when:
     * - @NotNull, @NotBlank, @Size, etc. constraints fail
     * - Request body fails DTO validation
     * 
     * Returns: 400 Bad Request with list of validation errors
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationException(
            MethodArgumentNotValidException ex) {
        
        log.warn("Validation failed: {}", ex.getMessage());
        
        // Extract field-level error messages
        List<String> details = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.toList());
        
        ErrorResponse response = new ErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "Bad Request",
                "Validation failed"
        ).withDetails(details);
        
        return ResponseEntity.badRequest().body(response);
    }
    
    /**
     * Handles missing required request parameters.
     * 
     * Triggered when:
     * - Required @RequestParam is not provided
     * 
     * Returns: 400 Bad Request
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleMissingParameter(
            MissingServletRequestParameterException ex) {
        
        log.warn("Missing parameter: {}", ex.getParameterName());
        
        ErrorResponse response = new ErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "Bad Request",
                "Missing required parameter: " + ex.getParameterName()
        );
        
        return ResponseEntity.badRequest().body(response);
    }
    
    /**
     * Handles type conversion errors in request parameters.
     * 
     * Triggered when:
     * - Parameter can't be converted to expected type
     * - e.g., "abc" for an Integer parameter
     * 
     * Returns: 400 Bad Request
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex) {
        
        log.warn("Type mismatch for parameter {}: {}", ex.getName(), ex.getValue());
        
        String message = String.format(
                "Parameter '%s' must be of type %s",
                ex.getName(),
                ex.getRequiredType() != null ? ex.getRequiredType().getSimpleName() : "unknown"
        );
        
        ErrorResponse response = new ErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "Bad Request",
                message
        );
        
        return ResponseEntity.badRequest().body(response);
    }
    
    /**
     * Handles malformed JSON in request body.
     * 
     * Triggered when:
     * - JSON syntax is invalid
     * - JSON can't be deserialized to DTO
     * 
     * Returns: 400 Bad Request
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableMessage(
            HttpMessageNotReadableException ex) {
        
        log.warn("Malformed request body: {}", ex.getMessage());
        
        ErrorResponse response = new ErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "Bad Request",
                "Malformed JSON request body"
        );
        
        return ResponseEntity.badRequest().body(response);
    }
    
    /**
     * Handles illegal argument exceptions from service layer.
     * 
     * Triggered when:
     * - Service validation fails (e.g., start > end)
     * - Invalid parameter combinations
     * 
     * Returns: 400 Bad Request
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgument(
            IllegalArgumentException ex) {
        
        log.warn("Illegal argument: {}", ex.getMessage());
        
        ErrorResponse response = new ErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "Bad Request",
                ex.getMessage()
        );
        
        return ResponseEntity.badRequest().body(response);
    }
    
    /**
     * Handles all unexpected exceptions.
     * 
     * This is the catch-all handler for any unhandled exceptions.
     * 
     * SECURITY: Never expose exception details to clients.
     * Always log the full stack trace for debugging.
     * 
     * Returns: 500 Internal Server Error
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGenericException(Exception ex) {
        // Log full stack trace for debugging
        log.error("Unexpected error occurred", ex);
        
        // Return generic message to client (no stack trace)
        ErrorResponse response = new ErrorResponse(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "Internal Server Error",
                "An unexpected error occurred. Please try again later."
        );
        
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
    }
}