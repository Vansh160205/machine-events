package com.example.machine_events.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

/**
 * DTO for batch event ingestion request.
 * 
 * WHY wrap List in a class?
 * 1. Cleaner API - can add metadata (batch ID, timestamp) later
 * 2. Better validation - @NotEmpty on the list itself
 * 3. Easier to extend without breaking clients
 * 
 * Example request body:
 * {
 *   "events": [
 *     { "eventId": "E-001", ... },
 *     { "eventId": "E-002", ... }
 *   ]
 * }
 */
public class BatchEventRequest {
    
    /**
     * List of events to process.
     * 
     * @Valid ensures each event in the list is validated
     * @NotEmpty ensures at least one event is provided
     */
    @Valid
    @NotEmpty(message = "At least one event is required")
    private List<MachineEventRequest> events;
    
    // ==========================================
    // CONSTRUCTORS
    // ==========================================
    
    public BatchEventRequest() {
    }
    
    public BatchEventRequest(List<MachineEventRequest> events) {
        this.events = events;
    }
    
    // ==========================================
    // GETTERS AND SETTERS
    // ==========================================
    
    public List<MachineEventRequest> getEvents() {
        return events;
    }
    
    public void setEvents(List<MachineEventRequest> events) {
        this.events = events;
    }
}