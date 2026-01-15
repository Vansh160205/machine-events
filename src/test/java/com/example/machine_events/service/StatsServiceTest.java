package com.example.machine_events.service;

import com.example.machine_events.dto.MachineStatsResponse;
import com.example.machine_events.dto.TopDefectLineResponse;
import com.example.machine_events.entity.MachineEvent;
import com.example.machine_events.repository.MachineEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration tests for StatsService.
 * 
 * Uses real database to verify aggregation queries work correctly.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class StatsServiceTest {
    
    @Autowired
    private StatsService statsService;
    
    @Autowired
    private MachineEventRepository repository;
    
    private final Instant baseTime = Instant.parse("2026-01-15T10:00:00Z");
    private final Instant receivedTime = Instant.now();
    
    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }
    
    // ==========================================
    // MACHINE STATS TESTS
    // ==========================================
    
    @Nested
    @DisplayName("Machine Stats")
    class MachineStatsTests {
        
        @Test
        @DisplayName("Returns correct counts for machine in window")
        void getMachineStats_returnsCorrectCounts() {
            // Given: events for M-001
            saveEvent("E-001", "M-001", baseTime, 5);
            saveEvent("E-002", "M-001", baseTime.plus(Duration.ofMinutes(30)), 3);
            saveEvent("E-003", "M-001", baseTime.plus(Duration.ofMinutes(45)), 2);
            // Different machine (should be excluded)
            saveEvent("E-004", "M-002", baseTime.plus(Duration.ofMinutes(15)), 10);
            
            // When: getting stats for M-001, window = 1 hour
            Instant start = baseTime;
            Instant end = baseTime.plus(Duration.ofHours(1));
            MachineStatsResponse stats = statsService.getMachineStats("M-001", start, end);
            
            // Then: correct counts
            assertThat(stats.getMachineId()).isEqualTo("M-001");
            assertThat(stats.getEventsCount()).isEqualTo(3);
            assertThat(stats.getDefectsCount()).isEqualTo(10); // 5+3+2
        }
        
        @Test
        @DisplayName("Excludes defectCount = -1 from defects sum")
        void getMachineStats_excludesMinusOneDefects() {
            // Given: events including one with defectCount = -1
            saveEvent("E-001", "M-001", baseTime, 5);
            saveEvent("E-002", "M-001", baseTime.plus(Duration.ofMinutes(10)), -1); // Excluded
            saveEvent("E-003", "M-001", baseTime.plus(Duration.ofMinutes(20)), 3);
            
            // When: getting stats
            Instant start = baseTime;
            Instant end = baseTime.plus(Duration.ofHours(1));
            MachineStatsResponse stats = statsService.getMachineStats("M-001", start, end);
            
            // Then: eventsCount includes all, defectsCount excludes -1
            assertThat(stats.getEventsCount()).isEqualTo(3);
            assertThat(stats.getDefectsCount()).isEqualTo(8); // 5+3, not 5+(-1)+3
        }
        
        @Test
        @DisplayName("Calculates correct defect rate")
        void getMachineStats_calculatesCorrectRate() {
            // Given: 10 defects in a 2-hour window
            saveEvent("E-001", "M-001", baseTime, 6);
            saveEvent("E-002", "M-001", baseTime.plus(Duration.ofHours(1)), 4);
            
            // When: getting stats for 2-hour window
            Instant start = baseTime;
            Instant end = baseTime.plus(Duration.ofHours(2));
            MachineStatsResponse stats = statsService.getMachineStats("M-001", start, end);
            
            // Then: rate = 10 defects / 2 hours = 5.0
            assertThat(stats.getDefectsCount()).isEqualTo(10);
            assertThat(stats.getAvgDefectRate()).isEqualTo(5.0);
        }
        
        @Test
        @DisplayName("Returns Healthy status when rate < 2.0")
        void getMachineStats_healthyStatus_whenRateBelowThreshold() {
            // Given: 1 defect in a 1-hour window (rate = 1.0)
            saveEvent("E-001", "M-001", baseTime, 1);
            
            // When: getting stats
            Instant start = baseTime;
            Instant end = baseTime.plus(Duration.ofHours(1));
            MachineStatsResponse stats = statsService.getMachineStats("M-001", start, end);
            
            // Then: status is Healthy
            assertThat(stats.getAvgDefectRate()).isEqualTo(1.0);
            assertThat(stats.getStatus()).isEqualTo("Healthy");
        }
        
        @Test
        @DisplayName("Returns Warning status when rate >= 2.0")
        void getMachineStats_warningStatus_whenRateAtOrAboveThreshold() {
            // Given: 4 defects in a 2-hour window (rate = 2.0)
            saveEvent("E-001", "M-001", baseTime, 4);
            
            // When: getting stats for 2-hour window
            Instant start = baseTime;
            Instant end = baseTime.plus(Duration.ofHours(2));
            MachineStatsResponse stats = statsService.getMachineStats("M-001", start, end);
            
            // Then: status is Warning (rate = 2.0, exactly at threshold)
            assertThat(stats.getAvgDefectRate()).isEqualTo(2.0);
            assertThat(stats.getStatus()).isEqualTo("Warning");
        }
        
        @Test
        @DisplayName("Returns Healthy with zero events")
        void getMachineStats_zeroEvents_returnsHealthy() {
            // Given: no events for M-001
            
            // When: getting stats
            Instant start = baseTime;
            Instant end = baseTime.plus(Duration.ofHours(1));
            MachineStatsResponse stats = statsService.getMachineStats("M-001", start, end);
            
            // Then: zero counts, rate 0, status Healthy
            assertThat(stats.getEventsCount()).isEqualTo(0);
            assertThat(stats.getDefectsCount()).isEqualTo(0);
            assertThat(stats.getAvgDefectRate()).isEqualTo(0.0);
            assertThat(stats.getStatus()).isEqualTo("Healthy");
        }
        
        @Test
        @DisplayName("Time window is start inclusive, end exclusive")
        void getMachineStats_timeWindowBoundaries() {
            // Given: events at exact boundaries
            Instant start = baseTime;
            Instant end = baseTime.plus(Duration.ofHours(1));
            
            saveEventAtTime("E-before", "M-001", start.minus(Duration.ofSeconds(1)), 1);
            saveEventAtTime("E-atStart", "M-001", start, 2); // Included
            saveEventAtTime("E-middle", "M-001", start.plus(Duration.ofMinutes(30)), 3); // Included
            saveEventAtTime("E-atEnd", "M-001", end, 4); // Excluded
            saveEventAtTime("E-after", "M-001", end.plus(Duration.ofSeconds(1)), 5);
            
            // When: getting stats
            MachineStatsResponse stats = statsService.getMachineStats("M-001", start, end);
            
            // Then: only atStart and middle included
            assertThat(stats.getEventsCount()).isEqualTo(2);
            assertThat(stats.getDefectsCount()).isEqualTo(5); // 2+3
        }
    }
    
    // ==========================================
    // TOP DEFECT LINES TESTS
    // ==========================================
    
    @Nested
    @DisplayName("Top Defect Lines")
    class TopDefectLinesTests {
        
        @Test
        @DisplayName("Returns lines ordered by defects descending")
        void getTopDefectLines_orderedByDefects() {
            // Given: lines with different defect counts
            saveEventOnLine("E-001", "Line-A", "F01", 5);
            saveEventOnLine("E-002", "Line-B", "F01", 15); // Most defects
            saveEventOnLine("E-003", "Line-C", "F01", 10);
            
            // When: getting top 3
            List<TopDefectLineResponse> results = statsService.getTopDefectLines(
                    "F01",
                    baseTime.minus(Duration.ofHours(1)),
                    baseTime.plus(Duration.ofHours(1)),
                    3);
            
            // Then: ordered by defects descending
            assertThat(results).hasSize(3);
            assertThat(results.get(0).getLineId()).isEqualTo("Line-B");
            assertThat(results.get(0).getTotalDefects()).isEqualTo(15);
            assertThat(results.get(1).getLineId()).isEqualTo("Line-C");
            assertThat(results.get(1).getTotalDefects()).isEqualTo(10);
            assertThat(results.get(2).getLineId()).isEqualTo("Line-A");
            assertThat(results.get(2).getTotalDefects()).isEqualTo(5);
        }
        
        @Test
        @DisplayName("Respects limit parameter")
        void getTopDefectLines_respectsLimit() {
            // Given: 5 lines
            saveEventOnLine("E-001", "Line-A", "F01", 10);
            saveEventOnLine("E-002", "Line-B", "F01", 20);
            saveEventOnLine("E-003", "Line-C", "F01", 15);
            saveEventOnLine("E-004", "Line-D", "F01", 5);
            saveEventOnLine("E-005", "Line-E", "F01", 25);
            
            // When: getting top 3
            List<TopDefectLineResponse> results = statsService.getTopDefectLines(
                    "F01",
                    baseTime.minus(Duration.ofHours(1)),
                    baseTime.plus(Duration.ofHours(1)),
                    3);
            
            // Then: only top 3 returned
            assertThat(results).hasSize(3);
            assertThat(results.get(0).getLineId()).isEqualTo("Line-E"); // 25
            assertThat(results.get(1).getLineId()).isEqualTo("Line-B"); // 20
            assertThat(results.get(2).getLineId()).isEqualTo("Line-C"); // 15
        }
        
        @Test
        @DisplayName("Filters by factoryId")
        void getTopDefectLines_filtersByFactory() {
            // Given: events in different factories
            saveEventOnLine("E-001", "Line-A", "F01", 10);
            saveEventOnLine("E-002", "Line-B", "F02", 100); // Different factory
            saveEventOnLine("E-003", "Line-C", "F01", 5);
            
            // When: getting top lines for F01
            List<TopDefectLineResponse> results = statsService.getTopDefectLines(
                    "F01",
                    baseTime.minus(Duration.ofHours(1)),
                    baseTime.plus(Duration.ofHours(1)),
                    10);
            
            // Then: only F01 lines returned
            assertThat(results).hasSize(2);
            assertThat(results).extracting(TopDefectLineResponse::getLineId)
                    .containsExactly("Line-A", "Line-C");
        }
        
        @Test
        @DisplayName("Aggregates multiple events per line")
        void getTopDefectLines_aggregatesEventsPerLine() {
            // Given: multiple events on same line
            saveEventOnLine("E-001", "Line-A", "F01", 5);
            saveEventOnLine("E-002", "Line-A", "F01", 3);
            saveEventOnLine("E-003", "Line-A", "F01", 2);
            
            // When: getting top lines
            List<TopDefectLineResponse> results = statsService.getTopDefectLines(
                    "F01",
                    baseTime.minus(Duration.ofHours(1)),
                    baseTime.plus(Duration.ofHours(1)),
                    10);
            
            // Then: aggregated correctly
            assertThat(results).hasSize(1);
            assertThat(results.get(0).getLineId()).isEqualTo("Line-A");
            assertThat(results.get(0).getTotalDefects()).isEqualTo(10); // 5+3+2
            assertThat(results.get(0).getEventCount()).isEqualTo(3);
        }
        
        @Test
        @DisplayName("Excludes -1 defects from sum but includes in event count")
        void getTopDefectLines_excludesMinusOneFromSum() {
            // Given: events including -1 defects
            saveEventOnLine("E-001", "Line-A", "F01", 5);
            saveEventOnLine("E-002", "Line-A", "F01", -1); // Excluded from sum
            saveEventOnLine("E-003", "Line-A", "F01", 3);
            
            // When: getting top lines
            List<TopDefectLineResponse> results = statsService.getTopDefectLines(
                    "F01",
                    baseTime.minus(Duration.ofHours(1)),
                    baseTime.plus(Duration.ofHours(1)),
                    10);
            
            // Then: -1 excluded from totalDefects, included in eventCount
            assertThat(results.get(0).getTotalDefects()).isEqualTo(8); // 5+3
            assertThat(results.get(0).getEventCount()).isEqualTo(3); // All 3 events
        }
        
        @Test
        @DisplayName("Calculates defectsPercent correctly")
        void getTopDefectLines_calculatesPercentCorrectly() {
            // Given: 10 defects across 4 events
            saveEventOnLine("E-001", "Line-A", "F01", 3);
            saveEventOnLine("E-002", "Line-A", "F01", 3);
            saveEventOnLine("E-003", "Line-A", "F01", 2);
            saveEventOnLine("E-004", "Line-A", "F01", 2);
            
            // When: getting top lines
            List<TopDefectLineResponse> results = statsService.getTopDefectLines(
                    "F01",
                    baseTime.minus(Duration.ofHours(1)),
                    baseTime.plus(Duration.ofHours(1)),
                    10);
            
            // Then: defectsPercent = (10/4)*100 = 250.00
            assertThat(results.get(0).getTotalDefects()).isEqualTo(10);
            assertThat(results.get(0).getEventCount()).isEqualTo(4);
            assertThat(results.get(0).getDefectsPercent()).isEqualTo(250.00);
        }
        
        @Test
        @DisplayName("Returns empty list when no events match")
        void getTopDefectLines_noEvents_returnsEmptyList() {
            // Given: no events
            
            // When: getting top lines
            List<TopDefectLineResponse> results = statsService.getTopDefectLines(
                    "F01",
                    baseTime.minus(Duration.ofHours(1)),
                    baseTime.plus(Duration.ofHours(1)),
                    10);
            
            // Then: empty list (not null)
            assertThat(results).isEmpty();
        }
    }
    
    // ==========================================
    // VALIDATION TESTS
    // ==========================================
    
    @Nested
    @DisplayName("Parameter Validation")
    class ValidationTests {
        
        @Test
        @DisplayName("Throws when start is after end")
        void getMachineStats_startAfterEnd_throws() {
            Instant start = baseTime.plus(Duration.ofHours(1));
            Instant end = baseTime;
            
            assertThatThrownBy(() -> statsService.getMachineStats("M-001", start, end))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Start time must be before end time");
        }
        
        @Test
        @DisplayName("Throws when start equals end")
        void getMachineStats_startEqualsEnd_throws() {
            assertThatThrownBy(() -> statsService.getMachineStats("M-001", baseTime, baseTime))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Start time must be before end time");
        }
        
        @Test
        @DisplayName("Throws when limit is zero")
        void getTopDefectLines_zeroLimit_throws() {
            assertThatThrownBy(() -> statsService.getTopDefectLines(
                    "F01", baseTime, baseTime.plus(Duration.ofHours(1)), 0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Limit must be positive");
        }
        
        @Test
        @DisplayName("Throws when limit is negative")
        void getTopDefectLines_negativeLimit_throws() {
            assertThatThrownBy(() -> statsService.getTopDefectLines(
                    "F01", baseTime, baseTime.plus(Duration.ofHours(1)), -1))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Limit must be positive");
        }
    }
    
    // ==========================================
    // HELPER METHODS
    // ==========================================
    
    private void saveEvent(String eventId, String machineId, Instant eventTime, int defectCount) {
        MachineEvent event = new MachineEvent(
                eventId,
                eventTime,
                receivedTime,
                machineId,
                "Line-Default",
                "Factory-Default",
                1000L,
                defectCount
        );
        repository.save(event);
    }
    
    private void saveEventAtTime(String eventId, String machineId, Instant eventTime, int defectCount) {
        saveEvent(eventId, machineId, eventTime, defectCount);
    }
    
    private void saveEventOnLine(String eventId, String lineId, String factoryId, int defectCount) {
        MachineEvent event = new MachineEvent(
                eventId,
                baseTime,
                receivedTime,
                "M-001",
                lineId,
                factoryId,
                1000L,
                defectCount
        );
        repository.save(event);
    }
}