package com.example.machine_events.controller;

import com.example.machine_events.dto.BatchEventRequest;
import com.example.machine_events.dto.MachineEventRequest;
import com.example.machine_events.repository.MachineEventRepository;
import tools.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.hamcrest.Matchers.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for EventController.
 * 
 * WHY @SpringBootTest + @AutoConfigureMockMvc?
 * - Full application context for realistic testing
 * - MockMvc for testing HTTP layer without starting server
 * - Tests the full request/response cycle
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class EventControllerTest {
    
    @Autowired
    private MockMvc mockMvc;
    
    @Autowired
    private ObjectMapper objectMapper;
    
    @Autowired
    private MachineEventRepository repository;
    
    private Instant now;
    
    @BeforeEach
    void setUp() {
        repository.deleteAll();
        now = Instant.now();
    }
    
    // ==========================================
    // SUCCESS CASES
    // ==========================================
    
    @Test
    @DisplayName("POST /events/batch - accepts valid events")
    void ingestBatch_validEvents_returns200() throws Exception {
        // Given: valid batch request
        BatchEventRequest request = new BatchEventRequest(List.of(
                createValidRequest("E-001"),
                createValidRequest("E-002")
        ));
        
        // When/Then: POST returns 200 with correct counts
        mockMvc.perform(post("/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(2))
                .andExpect(jsonPath("$.deduped").value(0))
                .andExpect(jsonPath("$.updated").value(0))
                .andExpect(jsonPath("$.rejected").value(0))
                .andExpect(jsonPath("$.rejectionDetails").isEmpty());
    }
    
    @Test
    @DisplayName("POST /events/batch - handles mixed valid/invalid events")
    void ingestBatch_mixedEvents_processesCorrectly() throws Exception {
        // Given: mix of valid and invalid events
        MachineEventRequest valid = createValidRequest("E-001");
        MachineEventRequest invalid = createValidRequest("E-002");
        invalid.setDurationMs(-100L); // Invalid
        
        BatchEventRequest request = new BatchEventRequest(List.of(valid, invalid));
        
        // When/Then: returns correct counts
        mockMvc.perform(post("/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.rejected").value(1))
                .andExpect(jsonPath("$.rejectionDetails", hasSize(1)))
                .andExpect(jsonPath("$.rejectionDetails[0].eventId").value("E-002"))
                .andExpect(jsonPath("$.rejectionDetails[0].reason", containsString("durationMs")));
    }
    
    @Test
    @DisplayName("POST /events/batch - deduplicates identical events")
    void ingestBatch_duplicateEvents_deduplicates() throws Exception {
        // Given: first batch
        BatchEventRequest firstBatch = new BatchEventRequest(List.of(
                createValidRequest("E-001")
        ));
        
        // Insert first event
        mockMvc.perform(post("/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(firstBatch)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1));
        
        // When: sending same event again
        mockMvc.perform(post("/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(firstBatch)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(0))
                .andExpect(jsonPath("$.deduped").value(1));
    }
    
    // ==========================================
    // VALIDATION ERROR CASES
    // ==========================================
    
    @Test
    @DisplayName("POST /events/batch - rejects empty events list")
    void ingestBatch_emptyList_returns400() throws Exception {
        // Given: empty events list
        BatchEventRequest request = new BatchEventRequest(new ArrayList<>());
        
        // When/Then: returns 400
        mockMvc.perform(post("/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Validation failed"));
    }
    
    @Test
    @DisplayName("POST /events/batch - rejects null events list")
    void ingestBatch_nullList_returns400() throws Exception {
        // Given: null events list
        String jsonWithNullEvents = "{\"events\": null}";
        
        // When/Then: returns 400
        mockMvc.perform(post("/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonWithNullEvents))
                .andExpect(status().isBadRequest());
    }
    
    @Test
    @DisplayName("POST /events/batch - rejects missing required fields")
    void ingestBatch_missingRequiredFields_returns400() throws Exception {
        // Given: event with missing fields
        String incompleteEvent = """
                {
                    "events": [{
                        "eventId": "E-001"
                    }]
                }
                """;
        
        // When/Then: returns 400 with validation errors
        mockMvc.perform(post("/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(incompleteEvent))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details", hasSize(greaterThan(0))));
    }
    
    @Test
    @DisplayName("POST /events/batch - rejects malformed JSON")
    void ingestBatch_malformedJson_returns400() throws Exception {
        // Given: malformed JSON
        String malformedJson = "{ this is not valid json }";
        
        // When/Then: returns 400
        mockMvc.perform(post("/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(malformedJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed JSON request body"));
    }
    
    // ==========================================
    // HELPER METHODS
    // ==========================================
    
    private MachineEventRequest createValidRequest(String eventId) {
        return new MachineEventRequest(
                eventId,
                now.minus(Duration.ofMinutes(5)),
                "M-001",
                "Line-A",
                "F01",
                5000L,
                3
        );
    }
}