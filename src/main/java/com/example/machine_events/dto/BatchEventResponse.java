package com.example.machine_events.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * DTO for batch event ingestion response.
 * 
 * WHY detailed response?
 * - Clients need to know what happened to each event
 * - Enables retry logic for rejected events
 * - Supports debugging and monitoring
 * 
 * Categories:
 * - accepted: new events stored successfully
 * - deduped: same eventId + same payload (no action needed)
 * - updated: same eventId + different payload + newer receivedTime
 * - rejected: failed validation with reasons
 */
public class BatchEventResponse {
    
    /**
     * Count of newly accepted events.
     */
    private int accepted;
    
    /**
     * Count of duplicate events (same eventId + identical payload).
     */
    private int deduped;
    
    /**
     * Count of events that updated existing records.
     */
    private int updated;
    
    /**
     * Count of rejected events.
     */
    private int rejected;
    
    /**
     * Detailed rejection information for failed events.
     * WHY a list? Clients need to know which events failed and why.
     */
    private List<RejectionDetail> rejectionDetails;
    
    // ==========================================
    // CONSTRUCTORS
    // ==========================================
    
    public BatchEventResponse() {
        this.rejectionDetails = new ArrayList<>();
    }
    
    // ==========================================
    // BUILDER-STYLE METHODS
    // ==========================================
    // WHY these methods?
    // - Fluent API for building response in service layer
    // - Cleaner than calling setters repeatedly
    // - Simpler than a full Builder pattern
    
    public void incrementAccepted() {
        this.accepted++;
    }
    
    public void incrementDeduped() {
        this.deduped++;
    }
    
    public void incrementUpdated() {
        this.updated++;
    }
    
    public void addRejection(String eventId, String reason) {
        this.rejected++;
        this.rejectionDetails.add(new RejectionDetail(eventId, reason));
    }
    
    // ==========================================
    // GETTERS AND SETTERS
    // ==========================================
    
    public int getAccepted() {
        return accepted;
    }
    
    public void setAccepted(int accepted) {
        this.accepted = accepted;
    }
    
    public int getDeduped() {
        return deduped;
    }
    
    public void setDeduped(int deduped) {
        this.deduped = deduped;
    }
    
    public int getUpdated() {
        return updated;
    }
    
    public void setUpdated(int updated) {
        this.updated = updated;
    }
    
    public int getRejected() {
        return rejected;
    }
    
    public void setRejected(int rejected) {
        this.rejected = rejected;
    }
    
    public List<RejectionDetail> getRejectionDetails() {
        return rejectionDetails;
    }
    
    public void setRejectionDetails(List<RejectionDetail> rejectionDetails) {
        this.rejectionDetails = rejectionDetails;
    }
    
    // ==========================================
    // NESTED CLASS FOR REJECTION DETAILS
    // ==========================================
    
    /**
     * Details about why a specific event was rejected.
     * 
     * WHY nested class?
     * - Only used in context of BatchEventResponse
     * - Keeps related code together
     * - Reduces number of files
     */
    public static class RejectionDetail {
        
        private String eventId;
        private String reason;
        
        public RejectionDetail() {
        }
        
        public RejectionDetail(String eventId, String reason) {
            this.eventId = eventId;
            this.reason = reason;
        }
        
        public String getEventId() {
            return eventId;
        }
        
        public void setEventId(String eventId) {
            this.eventId = eventId;
        }
        
        public String getReason() {
            return reason;
        }
        
        public void setReason(String reason) {
            this.reason = reason;
        }
    }
}
