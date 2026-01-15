package com.example.machine_events.controller;

import com.example.machine_events.entity.MachineEvent;
import com.example.machine_events.repository.MachineEventRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;

import static org.hamcrest.Matchers.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for StatsController.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class StatsControllerTest {
    
    @Autowired
    private MockMvc mockMvc;
    
    @Autowired
    private MachineEventRepository repository;
    
    private final Instant baseTime = Instant.parse("2026-01-15T10:00:00Z");
    private final Instant receivedTime = Instant.now();
    
    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }
    
    // ==========================================
    // GET /stats TESTS
    // ==========================================
    
    @Nested
    @DisplayName("GET /stats")
    class GetMachineStatsTests {
        
        @Test
        @DisplayName("Returns correct stats for machine")
        void getMachineStats_returnsCorrectStats() throws Exception {
            // Given: events for M-001
            saveEvent("E-001", "M-001", baseTime, 5);
            saveEvent("E-002", "M-001", baseTime.plus(Duration.ofMinutes(30)), 3);
            
            String start = baseTime.toString();
            String end = baseTime.plus(Duration.ofHours(1)).toString();
            
            // When/Then
            mockMvc.perform(get("/stats")
                            .param("machineId", "M-001")
                            .param("start", start)
                            .param("end", end))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.machineId").value("M-001"))
                    .andExpect(jsonPath("$.eventsCount").value(2))
                    .andExpect(jsonPath("$.defectsCount").value(8))
                    .andExpect(jsonPath("$.avgDefectRate").value(8.0)) // 8 defects / 1 hour
                    .andExpect(jsonPath("$.status").value("Warning")); // rate >= 2.0
        }
        
        @Test
        @DisplayName("Returns Healthy status when rate < 2.0")
        void getMachineStats_healthyStatus() throws Exception {
            // Given: 1 defect in 1 hour (rate = 1.0)
            saveEvent("E-001", "M-001", baseTime, 1);
            
            String start = baseTime.toString();
            String end = baseTime.plus(Duration.ofHours(1)).toString();
            
            // When/Then
            mockMvc.perform(get("/stats")
                            .param("machineId", "M-001")
                            .param("start", start)
                            .param("end", end))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.avgDefectRate").value(1.0))
                    .andExpect(jsonPath("$.status").value("Healthy"));
        }
        
        @Test
        @DisplayName("Excludes -1 defects from count")
        void getMachineStats_excludesMinusOne() throws Exception {
            // Given: events with -1 defect count
            saveEvent("E-001", "M-001", baseTime, 5);
            saveEvent("E-002", "M-001", baseTime.plus(Duration.ofMinutes(10)), -1);
            saveEvent("E-003", "M-001", baseTime.plus(Duration.ofMinutes(20)), 3);
            
            String start = baseTime.toString();
            String end = baseTime.plus(Duration.ofHours(1)).toString();
            
            // When/Then: eventsCount=3, defectsCount=8 (5+3, excluding -1)
            mockMvc.perform(get("/stats")
                            .param("machineId", "M-001")
                            .param("start", start)
                            .param("end", end))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.eventsCount").value(3))
                    .andExpect(jsonPath("$.defectsCount").value(8));
        }
        
        @Test
        @DisplayName("Returns 400 when missing machineId")
        void getMachineStats_missingMachineId_returns400() throws Exception {
            mockMvc.perform(get("/stats")
                            .param("start", baseTime.toString())
                            .param("end", baseTime.plus(Duration.ofHours(1)).toString()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message", containsString("machineId")));
        }
        
        @Test
        @DisplayName("Returns 400 when start after end")
        void getMachineStats_startAfterEnd_returns400() throws Exception {
            String start = baseTime.plus(Duration.ofHours(2)).toString();
            String end = baseTime.toString();
            
            mockMvc.perform(get("/stats")
                            .param("machineId", "M-001")
                            .param("start", start)
                            .param("end", end))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message", containsString("Start time must be before end time")));
        }
        
        @Test
        @DisplayName("Returns 400 for invalid date format")
        void getMachineStats_invalidDateFormat_returns400() throws Exception {
            mockMvc.perform(get("/stats")
                            .param("machineId", "M-001")
                            .param("start", "not-a-date")
                            .param("end", baseTime.toString()))
                    .andExpect(status().isBadRequest());
        }
    }
    
    // ==========================================
    // GET /stats/top-defect-lines TESTS
    // ==========================================
    
    @Nested
    @DisplayName("GET /stats/top-defect-lines")
    class GetTopDefectLinesTests {
        
        @Test
        @DisplayName("Returns lines ordered by defects")
        void getTopDefectLines_orderedByDefects() throws Exception {
            // Given: lines with different defect counts
            saveEventOnLine("E-001", "Line-A", "F01", 10);
            saveEventOnLine("E-002", "Line-B", "F01", 30);
            saveEventOnLine("E-003", "Line-C", "F01", 20);
            
            String from = baseTime.minus(Duration.ofHours(1)).toString();
            String to = baseTime.plus(Duration.ofHours(1)).toString();
            
            // When/Then: ordered by defects descending
            mockMvc.perform(get("/stats/top-defect-lines")
                            .param("factoryId", "F01")
                            .param("from", from)
                            .param("to", to))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(3)))
                    .andExpect(jsonPath("$[0].lineId").value("Line-B"))
                    .andExpect(jsonPath("$[0].totalDefects").value(30))
                    .andExpect(jsonPath("$[1].lineId").value("Line-C"))
                    .andExpect(jsonPath("$[1].totalDefects").value(20))
                    .andExpect(jsonPath("$[2].lineId").value("Line-A"))
                    .andExpect(jsonPath("$[2].totalDefects").value(10));
        }
        
        @Test
        @DisplayName("Respects limit parameter")
        void getTopDefectLines_respectsLimit() throws Exception {
            // Given: 5 lines
            saveEventOnLine("E-001", "Line-A", "F01", 10);
            saveEventOnLine("E-002", "Line-B", "F01", 20);
            saveEventOnLine("E-003", "Line-C", "F01", 30);
            saveEventOnLine("E-004", "Line-D", "F01", 40);
            saveEventOnLine("E-005", "Line-E", "F01", 50);
            
            String from = baseTime.minus(Duration.ofHours(1)).toString();
            String to = baseTime.plus(Duration.ofHours(1)).toString();
            
            // When/Then: returns only top 3
            mockMvc.perform(get("/stats/top-defect-lines")
                            .param("factoryId", "F01")
                            .param("from", from)
                            .param("to", to)
                            .param("limit", "3"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(3)))
                    .andExpect(jsonPath("$[0].lineId").value("Line-E"));
        }
        
        @Test
        @DisplayName("Uses default limit of 10")
        void getTopDefectLines_defaultLimit() throws Exception {
            // Given: 15 lines
            for (int i = 1; i <= 15; i++) {
                saveEventOnLine("E-" + i, "Line-" + i, "F01", i);
            }
            
            String from = baseTime.minus(Duration.ofHours(1)).toString();
            String to = baseTime.plus(Duration.ofHours(1)).toString();
            
            // When/Then: returns default 10
            mockMvc.perform(get("/stats/top-defect-lines")
                            .param("factoryId", "F01")
                            .param("from", from)
                            .param("to", to))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(10)));
        }
        
        @Test
        @DisplayName("Calculates defectsPercent correctly")
        void getTopDefectLines_calculatesPercent() throws Exception {
            // Given: 10 defects across 4 events = 250%
            saveEventOnLine("E-001", "Line-A", "F01", 3);
            saveEventOnLine("E-002", "Line-A", "F01", 3);
            saveEventOnLine("E-003", "Line-A", "F01", 2);
            saveEventOnLine("E-004", "Line-A", "F01", 2);
            
            String from = baseTime.minus(Duration.ofHours(1)).toString();
            String to = baseTime.plus(Duration.ofHours(1)).toString();
            
            // When/Then: (10/4)*100 = 250.00
            mockMvc.perform(get("/stats/top-defect-lines")
                            .param("factoryId", "F01")
                            .param("from", from)
                            .param("to", to))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].totalDefects").value(10))
                    .andExpect(jsonPath("$[0].eventCount").value(4))
                    .andExpect(jsonPath("$[0].defectsPercent").value(250.0));
        }
        
        @Test
        @DisplayName("Filters by factoryId")
        void getTopDefectLines_filtersByFactory() throws Exception {
            // Given: events in different factories
            saveEventOnLine("E-001", "Line-A", "F01", 10);
            saveEventOnLine("E-002", "Line-B", "F02", 100); // Different factory
            
            String from = baseTime.minus(Duration.ofHours(1)).toString();
            String to = baseTime.plus(Duration.ofHours(1)).toString();
            
            // When/Then: only F01 lines
            mockMvc.perform(get("/stats/top-defect-lines")
                            .param("factoryId", "F01")
                            .param("from", from)
                            .param("to", to))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(1)))
                    .andExpect(jsonPath("$[0].lineId").value("Line-A"));
        }
        
        @Test
        @DisplayName("Returns empty array when no events")
        void getTopDefectLines_noEvents_returnsEmptyArray() throws Exception {
            String from = baseTime.minus(Duration.ofHours(1)).toString();
            String to = baseTime.plus(Duration.ofHours(1)).toString();
            
            mockMvc.perform(get("/stats/top-defect-lines")
                            .param("factoryId", "F01")
                            .param("from", from)
                            .param("to", to))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(0)));
        }
        
        @Test
        @DisplayName("Returns 400 when missing factoryId")
        void getTopDefectLines_missingFactoryId_returns400() throws Exception {
            mockMvc.perform(get("/stats/top-defect-lines")
                            .param("from", baseTime.toString())
                            .param("to", baseTime.plus(Duration.ofHours(1)).toString()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message", containsString("factoryId")));
        }
    }
    
    // ==========================================
    // HELPER METHODS
    // ==========================================
    
    private void saveEvent(String eventId, String machineId, Instant eventTime, int defectCount) {
        MachineEvent event = new MachineEvent(
                eventId, eventTime, receivedTime,
                machineId, "Line-Default", "Factory-Default",
                1000L, defectCount
        );
        repository.save(event);
    }
    
    private void saveEventOnLine(String eventId, String lineId, String factoryId, int defectCount) {
        MachineEvent event = new MachineEvent(
                eventId, baseTime, receivedTime,
                "M-001", lineId, factoryId,
                1000L, defectCount
        );
        repository.save(event);
    }
}