package com.example.machine_events.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * JPA Entity representing a machine event from the factory floor.
 * 
 * DESIGN DECISIONS:
 * 
 * 1. WHY separate 'id' and 'eventId'?
 *    - 'id' is database-generated primary key (internal)
 *    - 'eventId' is business identifier from source system (external)
 *    - This allows deduplication logic on eventId while maintaining
 *      database referential integrity with auto-generated id
 * 
 * 2. WHY Instant for timestamps?
 *    - Instant is timezone-agnostic (stores UTC)
 *    - Avoids timezone conversion bugs
 *    - Industry standard for event timestamps
 * 
 * 3. WHY truncate timestamps to milliseconds?
 *    - Database may store with different precision (micro/milliseconds)
 *    - Ensures consistent comparison for deduplication
 *    - Millisecond precision is sufficient for event tracking
 * 
 * 4. WHY include lineId and factoryId?
 *    - Required for top-defect-lines query aggregation
 *    - In production, could be derived from machine registry
 *    - Here we accept them directly for simplicity
 */
@Entity
@Table(
    name = "machine_events",
    indexes = {
        // WHY index on eventId?
        // - Fast deduplication lookup: O(log n) instead of O(n)
        // - Every incoming event checks for duplicates
        @Index(name = "idx_event_id", columnList = "eventId", unique = true),
        
        // WHY composite index on machineId + eventTime?
        // - Stats query filters by machineId AND time range
        // - Composite index serves both conditions efficiently
        // - Order matters: machineId first (equality), then eventTime (range)
        @Index(name = "idx_machine_time", columnList = "machineId, eventTime"),
        
        // WHY composite index on factoryId + lineId + eventTime?
        // - Top-defect-lines query filters by factoryId, groups by lineId
        // - Covers the WHERE and GROUP BY clauses
        @Index(name = "idx_factory_line_time", columnList = "factoryId, lineId, eventTime")
    }
)
public class MachineEvent {
    
    /**
     * Database primary key - auto-generated.
     * WHY IDENTITY strategy?
     * - H2 supports it natively
     * - Simpler than SEQUENCE for this use case
     * - Works well with batch inserts in H2
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    /**
     * Business identifier from source system.
     * Used for deduplication - must be unique.
     */
    @Column(nullable = false, unique = true, length = 50)
    private String eventId;
    
    /**
     * When the event actually occurred (from source system).
     * Used for time-range queries in stats API.
     * Truncated to milliseconds for consistent comparison.
     */
    @Column(nullable = false)
    private Instant eventTime;
    
    /**
     * When our backend received and processed the event.
     * Set by backend, NOT from client request.
     * Used to resolve update conflicts (newer wins).
     * Truncated to milliseconds for consistent comparison.
     */
    @Column(nullable = false)
    private Instant receivedTime;
    
    /**
     * Identifier of the machine that produced this event.
     */
    @Column(nullable = false, length = 50)
    private String machineId;
    
    /**
     * Production line identifier.
     * Required for top-defect-lines aggregation.
     */
    @Column(nullable = false, length = 50)
    private String lineId;
    
    /**
     * Factory identifier.
     * Required for filtering in top-defect-lines query.
     */
    @Column(nullable = false, length = 50)
    private String factoryId;
    
    /**
     * Duration of the event in milliseconds.
     * Validation: must be >= 0 and <= 6 hours (21,600,000 ms)
     */
    @Column(nullable = false)
    private Long durationMs;
    
    /**
     * Number of defects detected.
     * Special value: -1 means "store but exclude from defect statistics"
     */
    @Column(nullable = false)
    private Integer defectCount;
    
    // ==========================================
    // CONSTRUCTORS
    // ==========================================
    
    /**
     * Default constructor required by JPA.
     * WHY protected? Prevents accidental use; JPA uses reflection.
     */
    protected MachineEvent() {
    }
    
    /**
     * Full constructor for creating events.
     * 
     * WHY truncate timestamps?
     * - Databases may store timestamps with varying precision
     * - H2 might use microseconds, other DBs might use milliseconds
     * - Truncating ensures consistent comparison for deduplication
     * - Millisecond precision is more than sufficient for event tracking
     * 
     * WHY builder pattern not used?
     * - Simpler to explain in interviews
     * - Fewer files to maintain
     * - Constructor makes required fields obvious
     */
    public MachineEvent(String eventId, Instant eventTime, Instant receivedTime,
                        String machineId, String lineId, String factoryId,
                        Long durationMs, Integer defectCount) {
        this.eventId = eventId;
        // Truncate to milliseconds for consistent DB storage and comparison
        this.eventTime = truncateToMillis(eventTime);
        this.receivedTime = truncateToMillis(receivedTime);
        this.machineId = machineId;
        this.lineId = lineId;
        this.factoryId = factoryId;
        this.durationMs = durationMs;
        this.defectCount = defectCount;
    }
    
    // ==========================================
    // PRIVATE HELPER METHODS
    // ==========================================
    
    /**
     * Truncates an Instant to millisecond precision.
     * 
     * WHY this helper?
     * - Centralizes truncation logic
     * - Handles null safely
     * - Clear intent in code
     * 
     * @param instant the instant to truncate (may be null)
     * @return truncated instant, or null if input was null
     */
    private static Instant truncateToMillis(Instant instant) {
        return instant != null ? instant.truncatedTo(ChronoUnit.MILLIS) : null;
    }
    
    // ==========================================
    // BUSINESS METHODS
    // ==========================================
    
    /**
     * Checks if this event should be counted in defect statistics.
     * WHY a method instead of checking in queries?
     * - Single source of truth for this business rule
     * - Easy to modify if rule changes
     * - Self-documenting code
     */
    public boolean shouldCountInDefectStats() {
        return defectCount != null && defectCount != -1;
    }
    
    /**
     * Returns defect count for statistics (0 if excluded).
     * WHY this helper?
     * - Encapsulates the -1 logic
     * - Callers don't need to know about special values
     */
    public int getDefectsForStats() {
        return shouldCountInDefectStats() ? defectCount : 0;
    }
    
    /**
     * Updates this event with data from another event.
     * Used when same eventId arrives with different payload.
     * 
     * WHY update in place vs create new?
     * - Maintains database id (referential integrity)
     * - More efficient than delete + insert
     * - Clear audit trail with receivedTime update
     */
    public void updateFrom(MachineEvent other) {
        this.eventTime = other.eventTime;
        this.receivedTime = other.receivedTime;
        this.machineId = other.machineId;
        this.lineId = other.lineId;
        this.factoryId = other.factoryId;
        this.durationMs = other.durationMs;
        this.defectCount = other.defectCount;
    }
    
    /**
     * Checks if payload differs from another event (same eventId).
     * Used to determine if update is needed.
     * 
     * NOTE: Timestamps are already truncated to milliseconds in constructor,
     * so comparison is consistent regardless of original precision.
     */
    public boolean hasSamePayload(MachineEvent other) {
        return Objects.equals(this.eventTime, other.eventTime) &&
               Objects.equals(this.machineId, other.machineId) &&
               Objects.equals(this.lineId, other.lineId) &&
               Objects.equals(this.factoryId, other.factoryId) &&
               Objects.equals(this.durationMs, other.durationMs) &&
               Objects.equals(this.defectCount, other.defectCount);
    }
    
    // ==========================================
    // GETTERS AND SETTERS
    // ==========================================
    // WHY explicit getters/setters instead of Lombok?
    // - No additional dependency
    // - Easier to debug (can set breakpoints)
    // - No "magic" to explain in interviews
    
    public Long getId() {
        return id;
    }
    
    public void setId(Long id) {
        this.id = id;
    }
    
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
        // Truncate on set to maintain consistency
        this.eventTime = truncateToMillis(eventTime);
    }
    
    public Instant getReceivedTime() {
        return receivedTime;
    }
    
    public void setReceivedTime(Instant receivedTime) {
        // Truncate on set to maintain consistency
        this.receivedTime = truncateToMillis(receivedTime);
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
    
    // ==========================================
    // OBJECT METHODS
    // ==========================================
    
    /**
     * WHY override equals/hashCode on eventId only?
     * - eventId is the business key (unique identifier)
     * - Two events with same eventId ARE the same event
     * - Database id might not exist yet for new entities
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        MachineEvent that = (MachineEvent) o;
        return Objects.equals(eventId, that.eventId);
    }
    
    @Override
    public int hashCode() {
        return Objects.hash(eventId);
    }
    
    @Override
    public String toString() {
        return "MachineEvent{" +
                "id=" + id +
                ", eventId='" + eventId + '\'' +
                ", machineId='" + machineId + '\'' +
                ", eventTime=" + eventTime +
                ", defectCount=" + defectCount +
                '}';
    }
}