package com.example.machine_events.repository;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import com.example.machine_events.entity.MachineEvent;

/**
 * Repository integration tests.
 * 
 * WHY @DataJpaTest?
 * - Configures in-memory H2 database for testing
 * - Only loads JPA-related beans (fast startup)
 * - Each test runs in a transaction that rolls back
 * - Perfect for testing repository queries
 */
@DataJpaTest
class MachineEventRepositoryTest {
    
    @Autowired
    private MachineEventRepository repository;
    
    // Fixed timestamps for predictable testing
    private final Instant baseTime = Instant.parse("2026-01-15T10:00:00Z");
    private final Instant receivedTime = Instant.now();
    
    @BeforeEach
    void setUp() {
        // Clean slate for each test
        repository.deleteAll();
    }
    
    // ==========================================
    // DEDUPLICATION TESTS
    // ==========================================
    
    @Test
    @DisplayName("findByEventId returns event when exists")
    void findByEventId_whenExists_returnsEvent() {
        // Given: an event in the database
        MachineEvent event = createEvent("E-001", "M-001", 5);
        repository.save(event);
        
        // When: searching by eventId
        Optional<MachineEvent> result = repository.findByEventId("E-001");
        
        // Then: event is found
        assertThat(result).isPresent();
        assertThat(result.get().getEventId()).isEqualTo("E-001");
    }
    
    @Test
    @DisplayName("findByEventId returns empty when not exists")
    void findByEventId_whenNotExists_returnsEmpty() {
        // When: searching for non-existent event
        Optional<MachineEvent> result = repository.findByEventId("DOES-NOT-EXIST");
        
        // Then: result is empty
        assertThat(result).isEmpty();
    }
    
    @Test
    @DisplayName("findByEventIdIn returns matching events only")
    void findByEventIdIn_returnsMatchingEvents() {
        // Given: multiple events
        repository.save(createEvent("E-001", "M-001", 1));
        repository.save(createEvent("E-002", "M-001", 2));
        repository.save(createEvent("E-003", "M-001", 3));
        
        // When: querying for subset
        List<MachineEvent> results = repository.findByEventIdIn(
                Set.of("E-001", "E-003", "E-999"));
        
        // Then: only existing events returned
        assertThat(results).hasSize(2);
        assertThat(results).extracting(MachineEvent::getEventId)
                .containsExactlyInAnyOrder("E-001", "E-003");
    }
    
    // ==========================================
    // MACHINE STATS TESTS
    // ==========================================
    
    @Test
    @DisplayName("countByMachineIdAndTimeWindow counts events in range")
    void countByMachineIdAndTimeWindow_countsCorrectly() {
        // Given: events at different times
        // baseTime = 10:00, so we create events at 10:00, 11:00, 12:00
        repository.save(createEventAtTime("E-001", "M-001", baseTime, 1));
        repository.save(createEventAtTime("E-002", "M-001", baseTime.plus(1, ChronoUnit.HOURS), 2));
        repository.save(createEventAtTime("E-003", "M-001", baseTime.plus(2, ChronoUnit.HOURS), 3));
        repository.save(createEventAtTime("E-004", "M-002", baseTime.plus(1, ChronoUnit.HOURS), 4)); // Different machine
        
        // When: counting M-001 events from 10:00 to 12:00 (exclusive)
        // Should include 10:00 and 11:00, but NOT 12:00
        long count = repository.countByMachineIdAndTimeWindow(
                "M-001",
                baseTime,
                baseTime.plus(2, ChronoUnit.HOURS));
        
        // Then: only 2 events in range
        assertThat(count).isEqualTo(2);
    }
    
    @Test
    @DisplayName("sumDefectsByMachineIdAndTimeWindow excludes -1 values")
    void sumDefects_excludesMinusOne() {
        // Given: events with various defect counts including -1
        repository.save(createEvent("E-001", "M-001", 5));
        repository.save(createEvent("E-002", "M-001", 3));
        repository.save(createEvent("E-003", "M-001", -1)); // Should be excluded
        repository.save(createEvent("E-004", "M-001", 2));
        
        // When: summing defects
        long total = repository.sumDefectsByMachineIdAndTimeWindow(
                "M-001",
                baseTime.minus(1, ChronoUnit.HOURS),
                baseTime.plus(1, ChronoUnit.HOURS));
        
        // Then: sum is 5+3+2=10, not including -1
        assertThat(total).isEqualTo(10);
    }
    
    @Test
    @DisplayName("sumDefectsByMachineIdAndTimeWindow returns 0 when no events")
    void sumDefects_returnsZeroWhenNoEvents() {
        // When: summing for empty result
        long total = repository.sumDefectsByMachineIdAndTimeWindow(
                "NON-EXISTENT",
                baseTime,
                baseTime.plus(1, ChronoUnit.HOURS));
        
        // Then: returns 0, not null
        assertThat(total).isEqualTo(0);
    }
    
    // ==========================================
    // TIME WINDOW BOUNDARY TESTS
    // ==========================================
    
    @Test
    @DisplayName("Time window is start inclusive, end exclusive")
    void timeWindow_startInclusiveEndExclusive() {
        // Given: events exactly at window boundaries
        Instant start = baseTime;
        Instant end = baseTime.plus(1, ChronoUnit.HOURS);
        
        repository.save(createEventAtTime("E-before", "M-001", start.minus(1, ChronoUnit.SECONDS), 1));
        repository.save(createEventAtTime("E-atStart", "M-001", start, 2)); // Should be included
        repository.save(createEventAtTime("E-middle", "M-001", start.plus(30, ChronoUnit.MINUTES), 3)); // Included
        repository.save(createEventAtTime("E-atEnd", "M-001", end, 4)); // Should be EXCLUDED
        repository.save(createEventAtTime("E-after", "M-001", end.plus(1, ChronoUnit.SECONDS), 5));
        
        // When: counting events in [start, end)
        long count = repository.countByMachineIdAndTimeWindow("M-001", start, end);
        
        // Then: only 2 events (atStart and middle)
        assertThat(count).isEqualTo(2);
    }
    
    // ==========================================
    // TOP DEFECT LINES TESTS
    // ==========================================
    
    @Test
    @DisplayName("findTopDefectLines groups by lineId and orders by defects")
    void findTopDefectLines_groupsAndOrdersCorrectly() {
        // Given: events on different lines in same factory
        String factoryId = "F01";
        
        // Line-A: 10 defects total
        repository.save(createEventOnLine("E-001", "M-001", "Line-A", factoryId, 7));
        repository.save(createEventOnLine("E-002", "M-002", "Line-A", factoryId, 3));
        
        // Line-B: 15 defects total (should be first)
        repository.save(createEventOnLine("E-003", "M-003", "Line-B", factoryId, 15));
        
        // Line-C: 5 defects total
        repository.save(createEventOnLine("E-004", "M-004", "Line-C", factoryId, 5));
        
        // Different factory (should be excluded)
        repository.save(createEventOnLine("E-005", "M-005", "Line-X", "F02", 100));
        
        // When: querying top 2 lines for F01
        List<MachineEventRepository.LineDefectProjection> results = 
                repository.findTopDefectLines(
                        factoryId,
                        baseTime.minus(1, ChronoUnit.HOURS),
                        baseTime.plus(1, ChronoUnit.HOURS),
                        2);
        
        // Then: returns Line-B (15) and Line-A (10), in that order
        assertThat(results).hasSize(2);
        assertThat(results.get(0).getLineId()).isEqualTo("Line-B");
        assertThat(results.get(0).getTotalDefects()).isEqualTo(15L);
        assertThat(results.get(1).getLineId()).isEqualTo("Line-A");
        assertThat(results.get(1).getTotalDefects()).isEqualTo(10L);
    }
    
    @Test
    @DisplayName("findTopDefectLines excludes -1 defects from sum")
    void findTopDefectLines_excludesMinusOneDefects() {
        // Given: events with some -1 defect counts
        String factoryId = "F01";
        
        repository.save(createEventOnLine("E-001", "M-001", "Line-A", factoryId, 5));
        repository.save(createEventOnLine("E-002", "M-002", "Line-A", factoryId, -1)); // Excluded from sum
        repository.save(createEventOnLine("E-003", "M-003", "Line-A", factoryId, 3));
        
        // When: querying
        List<MachineEventRepository.LineDefectProjection> results = 
                repository.findTopDefectLines(
                        factoryId,
                        baseTime.minus(1, ChronoUnit.HOURS),
                        baseTime.plus(1, ChronoUnit.HOURS),
                        10);
        
        // Then: sum is 5+3=8 (not 5+(-1)+3=7), eventCount includes all 3
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getTotalDefects()).isEqualTo(8L);
        assertThat(results.get(0).getEventCount()).isEqualTo(3L);
    }
    
    // ==========================================
    // HELPER METHODS
    // ==========================================
    
    /**
     * Creates a simple event with given parameters.
     * Uses default values for other fields.
     */
    private MachineEvent createEvent(String eventId, String machineId, int defectCount) {
        return new MachineEvent(
                eventId,
                baseTime,
                receivedTime,
                machineId,
                "Line-Default",
                "Factory-Default",
                1000L,
                defectCount
        );
    }
    
    /**
     * Creates an event with specific event time.
     */
    private MachineEvent createEventAtTime(String eventId, String machineId, 
                                            Instant eventTime, int defectCount) {
        return new MachineEvent(
                eventId,
                eventTime,
                receivedTime,
                machineId,
                "Line-Default",
                "Factory-Default",
                1000L,
                defectCount
        );
    }
    
    /**
     * Creates an event on a specific line and factory.
     */
    private MachineEvent createEventOnLine(String eventId, String machineId,
                                            String lineId, String factoryId,
                                            int defectCount) {
        return new MachineEvent(
                eventId,
                baseTime,
                receivedTime,
                machineId,
                lineId,
                factoryId,
                1000L,
                defectCount
        );
    }
}