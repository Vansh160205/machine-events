package com.example.machine_events.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * DTO for a single line in top-defect-lines response.
 * 
 * Returned by: GET /stats/top-defect-lines?factoryId=...&from=...&to=...&limit=...
 * 
 * CALCULATIONS:
 * - defectsPercent = (totalDefects / eventCount) * 100
 * - Rounded to 2 decimal places
 */
public class TopDefectLineResponse {
    
    private String lineId;
    private long totalDefects;
    private long eventCount;
    private double defectsPercent;
    
    // ==========================================
    // CONSTRUCTORS
    // ==========================================
    
    public TopDefectLineResponse() {
    }
    
    /**
     * Constructor that calculates defectsPercent automatically.
     * 
     * WHY calculate in constructor?
     * - Ensures defectsPercent is always consistent with other fields
     * - Single place for rounding logic
     * - Prevents calculation errors
     */
    public TopDefectLineResponse(String lineId, long totalDefects, long eventCount) {
        this.lineId = lineId;
        this.totalDefects = totalDefects;
        this.eventCount = eventCount;
        this.defectsPercent = calculateDefectsPercent(totalDefects, eventCount);
    }
    
    /**
     * Calculates defects per 100 events, rounded to 2 decimal places.
     * 
     * WHY BigDecimal for calculation?
     * - Precise decimal arithmetic
     * - Consistent rounding behavior
     * - Avoids floating-point errors
     */
    private static double calculateDefectsPercent(long defects, long events) {
        if (events == 0) {
            return 0.0;
        }
        
        BigDecimal defectsBd = BigDecimal.valueOf(defects);
        BigDecimal eventsBd = BigDecimal.valueOf(events);
        BigDecimal hundred = BigDecimal.valueOf(100);
        
        // (defects / events) * 100, rounded to 2 decimal places
        return defectsBd
                .multiply(hundred)
                .divide(eventsBd, 2, RoundingMode.HALF_UP)
                .doubleValue();
    }
    
    // ==========================================
    // GETTERS AND SETTERS
    // ==========================================
    
    public String getLineId() {
        return lineId;
    }
    
    public void setLineId(String lineId) {
        this.lineId = lineId;
    }
    
    public long getTotalDefects() {
        return totalDefects;
    }
    
    public void setTotalDefects(long totalDefects) {
        this.totalDefects = totalDefects;
    }
    
    public long getEventCount() {
        return eventCount;
    }
    
    public void setEventCount(long eventCount) {
        this.eventCount = eventCount;
    }
    
    public double getDefectsPercent() {
        return defectsPercent;
    }
    
    public void setDefectsPercent(double defectsPercent) {
        this.defectsPercent = defectsPercent;
    }
}