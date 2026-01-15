package com.example.machine_events.dto;

/**
 * DTO for machine statistics response.
 * 
 * Returned by: GET /stats?machineId=...&start=...&end=...
 * 
 * BUSINESS RULES:
 * - eventsCount: total events in window
 * - defectsCount: sum of defects (excludes -1 values)
 * - avgDefectRate: defectsCount / windowHours
 * - status: "Healthy" if rate < 2.0, "Warning" otherwise
 */
public class MachineStatsResponse {
    
    private String machineId;
    private long eventsCount;
    private long defectsCount;
    private double avgDefectRate;
    private String status;
    
    // ==========================================
    // CONSTRUCTORS
    // ==========================================
    
    public MachineStatsResponse() {
    }
    
    public MachineStatsResponse(String machineId, long eventsCount, 
                                 long defectsCount, double avgDefectRate, 
                                 String status) {
        this.machineId = machineId;
        this.eventsCount = eventsCount;
        this.defectsCount = defectsCount;
        this.avgDefectRate = avgDefectRate;
        this.status = status;
    }
    
    // ==========================================
    // GETTERS AND SETTERS
    // ==========================================
    
    public String getMachineId() {
        return machineId;
    }
    
    public void setMachineId(String machineId) {
        this.machineId = machineId;
    }
    
    public long getEventsCount() {
        return eventsCount;
    }
    
    public void setEventsCount(long eventsCount) {
        this.eventsCount = eventsCount;
    }
    
    public long getDefectsCount() {
        return defectsCount;
    }
    
    public void setDefectsCount(long defectsCount) {
        this.defectsCount = defectsCount;
    }
    
    public double getAvgDefectRate() {
        return avgDefectRate;
    }
    
    public void setAvgDefectRate(double avgDefectRate) {
        this.avgDefectRate = avgDefectRate;
    }
    
    public String getStatus() {
        return status;
    }
    
    public void setStatus(String status) {
        this.status = status;
    }
}