package com.example.machine_events.dto;


import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Standardized error response for API errors.
 * 
 * WHY a dedicated error DTO?
 * - Consistent error format across all endpoints
 * - Clients can parse errors predictably
 * - Includes useful debugging information
 * 
 * Example response:
 * {
 *   "timestamp": "2026-01-15T10:00:00Z",
 *   "status": 400,
 *   "error": "Bad Request",
 *   "message": "Validation failed",
 *   "details": ["machineId is required", "start must be before end"]
 * }
 */
public class ErrorResponse {
    
    private Instant timestamp;
    private int status;
    private String error;
    private String message;
    private List<String> details;
    
    // ==========================================
    // CONSTRUCTORS
    // ==========================================
    
    public ErrorResponse() {
        this.timestamp = Instant.now();
        this.details = new ArrayList<>();
    }
    
    public ErrorResponse(int status, String error, String message) {
        this();
        this.status = status;
        this.error = error;
        this.message = message;
    }
    
    // ==========================================
    // BUILDER-STYLE METHODS
    // ==========================================
    
    public ErrorResponse addDetail(String detail) {
        this.details.add(detail);
        return this;
    }
    
    public ErrorResponse withDetails(List<String> details) {
        this.details = new ArrayList<>(details);
        return this;
    }
    
    // ==========================================
    // GETTERS AND SETTERS
    // ==========================================
    
    public Instant getTimestamp() {
        return timestamp;
    }
    
    public void setTimestamp(Instant timestamp) {
        this.timestamp = timestamp;
    }
    
    public int getStatus() {
        return status;
    }
    
    public void setStatus(int status) {
        this.status = status;
    }
    
    public String getError() {
        return error;
    }
    
    public void setError(String error) {
        this.error = error;
    }
    
    public String getMessage() {
        return message;
    }
    
    public void setMessage(String message) {
        this.message = message;
    }
    
    public List<String> getDetails() {
        return details;
    }
    
    public void setDetails(List<String> details) {
        this.details = details;
    }
}