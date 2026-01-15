package com.example.machine_events.dto;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * DTO for a single machine event in the batch request.
 * 
 * WHY a separate DTO from Entity?
 * 1. API contract is independent of database schema
 * 2. Validation annotations belong on API layer
 * 3. Can evolve API without changing persistence
 * 4. receivedTime is NOT accepted from client (security)
 * 
 * VALIDATION STRATEGY:
 * - Use Bean Validation for simple rules (@NotNull, @Size)
 * - Complex rules (duration range, future time) in service layer
 * - This gives better error messages and flexibility
 */
public class MachineEventRequest {
    
    @NotBlank(message = "eventId is required")
    @Size(max = 50, message = "eventId must be at most 50 characters")
    private String eventId;
    
    @NotNull(message = "eventTime is required")
    private Instant eventTime;
    
    // NOTE: receivedTime is intentionally NOT here
    // Backend sets this value, ignoring any client-provided value
    // This prevents clients from manipulating update priority
    
    @NotBlank(message = "machineId is required")
    @Size(max = 50, message = "machineId must be at most 50 characters")
    private String machineId;
    
    @NotBlank(message = "lineId is required")
    @Size(max = 50, message = "lineId must be at most 50 characters")
    private String lineId;
    
    @NotBlank(message = "factoryId is required")
    @Size(max = 50, message = "factoryId must be at most 50 characters")
    private String factoryId;
    
    @NotNull(message = "durationMs is required")
    private Long durationMs;
    // NOTE: Range validation (0 to 6 hours) done in service layer
    // for better error messages in batch response
    
    @NotNull(message = "defectCount is required")
    private Integer defectCount;
    // NOTE: -1 is valid (special value), so no @Min constraint here
    
    // ==========================================
    // CONSTRUCTORS
    // ==========================================
    
    public MachineEventRequest() {
    }
    
    public MachineEventRequest(String eventId, Instant eventTime, String machineId,
                                String lineId, String factoryId,
                                Long durationMs, Integer defectCount) {
        this.eventId = eventId;
        this.eventTime = eventTime;
        this.machineId = machineId;
        this.lineId = lineId;
        this.factoryId = factoryId;
        this.durationMs = durationMs;
        this.defectCount = defectCount;
    }
    
    // ==========================================
    // GETTERS AND SETTERS
    // ==========================================
    
    public String getEventId() {
        return eventId;
    }
    
    public void setEventId(String eventId) {
        this.eventId = eventId;
    }
    
    public Instant getEventTime() {
        return eventTime;
    }
    
    public void setEventTime(Instant eventTime) {
        this.eventTime = eventTime;
    }
    
    public String getMachineId() {
        return machineId;
    }
    
    public void setMachineId(String machineId) {
        this.machineId = machineId;
    }
    
    public String getLineId() {
        return lineId;
    }
    
    public void setLineId(String lineId) {
        this.lineId = lineId;
    }
    
    public String getFactoryId() {
        return factoryId;
    }
    
    public void setFactoryId(String factoryId) {
        this.factoryId = factoryId;
    }
    
    public Long getDurationMs() {
        return durationMs;
    }
    
    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }
    
    public Integer getDefectCount() {
        return defectCount;
    }
    
    public void setDefectCount(Integer defectCount) {
        this.defectCount = defectCount;
    }
    
    @Override
    public String toString() {
        return "MachineEventRequest{" +
                "eventId='" + eventId + '\'' +
                ", machineId='" + machineId + '\'' +
                ", eventTime=" + eventTime +
                '}';
    }
}