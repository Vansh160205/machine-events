package com.example.machine_events.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.machine_events.entity.MachineEvent;

/**
 * Repository for MachineEvent persistence operations.
 * 
 * WHY extend JpaRepository?
 * - Provides CRUD operations out of the box
 * - Includes pagination and sorting support
 * - Enables custom query methods with @Query
 * 
 * DESIGN DECISIONS:
 * 
 * 1. WHY JPQL instead of native SQL?
 *    - Database-agnostic (works with H2 and PostgreSQL)
 *    - Type-safe with entity field names
 *    - Easier to maintain when entity changes
 * 
 * 2. WHY projection interfaces for aggregations?
 *    - Clean way to map aggregate results
 *    - No need for Object[] casting
 *    - Spring Data handles the mapping automatically
 */
@Repository
public interface MachineEventRepository extends JpaRepository<MachineEvent, Long> {
    
    // ==========================================
    // DEDUPLICATION QUERIES
    // ==========================================
    
    /**
     * Find event by business identifier for deduplication.
     * 
     * WHY Optional return type?
     * - Explicitly handles "not found" case
     * - No null checks needed in calling code
     * - Modern Java idiom
     * 
     * PERFORMANCE: Uses idx_event_id index (unique)
     */
    Optional<MachineEvent> findByEventId(String eventId);
    
    /**
     * Find multiple events by their eventIds.
     * 
     * WHY this method?
     * - Batch lookup for deduplication (one query instead of N)
     * - Critical for performance with large batches
     * - Uses IN clause which databases optimize well
     * 
     * USAGE: Called once per batch to fetch all existing events
     */
    @Query("SELECT e FROM MachineEvent e WHERE e.eventId IN :eventIds")
    List<MachineEvent> findByEventIdIn(@Param("eventIds") Collection<String> eventIds);
    
    // ==========================================
    // MACHINE STATS QUERIES
    // ==========================================
    
    /**
     * Count events for a machine in a time window.
     * 
     * TIME WINDOW: start inclusive, end exclusive [start, end)
     * 
     * WHY separate count query?
     * - Simple and clear intent
     * - Optimized by database (COUNT is fast)
     * - Uses idx_machine_time index
     * 
     * @param machineId the machine to query
     * @param start inclusive start time
     * @param end exclusive end time
     * @return number of events in window
     */
    @Query("SELECT COUNT(e) FROM MachineEvent e " +
           "WHERE e.machineId = :machineId " +
           "AND e.eventTime >= :start " +
           "AND e.eventTime < :end")
    long countByMachineIdAndTimeWindow(
            @Param("machineId") String machineId,
            @Param("start") Instant start,
            @Param("end") Instant end);
    
    /**
     * Sum defects for a machine in a time window.
     * 
     * IMPORTANT: Excludes events where defectCount = -1
     * This implements the "store but ignore in stats" requirement.
     * 
     * WHY COALESCE?
     * - Returns 0 when no events match (instead of null)
     * - Avoids NullPointerException in calling code
     * - Standard SQL pattern for sum with no results
     * 
     * @param machineId the machine to query
     * @param start inclusive start time
     * @param end exclusive end time
     * @return total defects (excluding -1 values)
     */
    @Query("SELECT COALESCE(SUM(e.defectCount), 0) FROM MachineEvent e " +
           "WHERE e.machineId = :machineId " +
           "AND e.eventTime >= :start " +
           "AND e.eventTime < :end " +
           "AND e.defectCount != -1")
    long sumDefectsByMachineIdAndTimeWindow(
            @Param("machineId") String machineId,
            @Param("start") Instant start,
            @Param("end") Instant end);
    
    // ==========================================
    // TOP DEFECT LINES QUERY
    // ==========================================
    
    /**
     * Get top defect lines for a factory in a time window.
     * 
     * WHY a projection interface?
     * - Maps the SELECT clause to a typed interface
     * - Spring Data creates proxy implementation automatically
     * - Much cleaner than Object[] or Tuple
     * 
     * QUERY EXPLANATION:
     * 1. Filter by factoryId and time window
     * 2. Exclude defectCount = -1 from aggregation
     * 3. Group by lineId
     * 4. Order by totalDefects descending
     * 5. Limit results
     * 
     * WHY native query for LIMIT?
     * - JPQL doesn't have LIMIT clause directly
     * - Could use Pageable, but native is clearer here
     * - H2 supports standard SQL LIMIT syntax
     */
    @Query(value = 
           "SELECT " +
           "  e.line_id AS lineId, " +
           "  SUM(CASE WHEN e.defect_count != -1 THEN e.defect_count ELSE 0 END) AS totalDefects, " +
           "  COUNT(*) AS eventCount " +
           "FROM machine_events e " +
           "WHERE e.factory_id = :factoryId " +
           "AND e.event_time >= :start " +
           "AND e.event_time < :end " +
           "GROUP BY e.line_id " +
           "ORDER BY totalDefects DESC " +
           "LIMIT :limit",
           nativeQuery = true)
    List<LineDefectProjection> findTopDefectLines(
            @Param("factoryId") String factoryId,
            @Param("start") Instant start,
            @Param("end") Instant end,
            @Param("limit") int limit);
    
    // ==========================================
    // PROJECTION INTERFACE
    // ==========================================
    
    /**
     * Projection interface for top defect lines query result.
     * 
     * WHY interface projection?
     * - Spring Data JPA creates implementation at runtime
     * - Method names must match column aliases in query (case-insensitive)
     * - Type-safe access to aggregation results
     * 
     * HOW IT WORKS:
     * - Query aliases: lineId, totalDefects, eventCount
     * - Interface methods: getLineId(), getTotalDefects(), getEventCount()
     * - Spring matches by name and creates proxy
     */
    interface LineDefectProjection {
        String getLineId();
        Long getTotalDefects();
        Long getEventCount();
    }
    
    // ==========================================
    // UTILITY QUERIES
    // ==========================================
    
    /**
     * Check if an event with given eventId exists.
     * 
     * WHY this method?
     * - Faster than findByEventId when you only need existence check
     * - Returns boolean instead of loading entire entity
     * - Useful for quick dedup check (though we use batch lookup)
     */
    boolean existsByEventId(String eventId);
    
    /**
     * Delete all events for a machine.
     * 
     * WHY this method?
     * - Useful for testing cleanup
     * - Could be used for GDPR data deletion
     */
    void deleteByMachineId(String machineId);
    
    /**
     * Find events for a machine in time window (for detailed queries).
     * 
     * WHY not used in stats?
     * - Stats use aggregation queries (faster)
     * - This is for cases where individual events are needed
     * - Could be used for event export or detailed debugging
     */
    @Query("SELECT e FROM MachineEvent e " +
           "WHERE e.machineId = :machineId " +
           "AND e.eventTime >= :start " +
           "AND e.eventTime < :end " +
           "ORDER BY e.eventTime ASC")
    List<MachineEvent> findByMachineIdAndTimeWindow(
            @Param("machineId") String machineId,
            @Param("start") Instant start,
            @Param("end") Instant end);
}