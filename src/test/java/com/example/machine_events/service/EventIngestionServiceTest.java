package com.example.machine_events.service;

import com.example.machine_events.dto.BatchEventRequest;
import com.example.machine_events.dto.BatchEventResponse;
import com.example.machine_events.dto.MachineEventRequest;
import com.example.machine_events.entity.MachineEvent;
import com.example.machine_events.repository.MachineEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for EventIngestionService.
 * 
 * WHY @SpringBootTest instead of unit tests?
 * - Need real database for deduplication tests
 * - Need actual transaction behavior
 * - Testing the integration of service + repository
 * 
 * WHY @DirtiesContext?
 * - Each test class gets fresh context
 * - Prevents test pollution from database state
 * 
 * IMPORTANT: We use a FIXED_CLOCK for all tests to ensure predictable behavior.
 * Both ValidationService and IngestionService use the same clock.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class EventIngestionServiceTest {
    
    @Autowired
    private MachineEventRepository repository;
    
    // Fixed time for testing - all services will use this
    private static final Instant FIXED_NOW = Instant.parse("2026-01-15T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    
    // We create our own services with controlled clocks
    private EventValidationService validationService;
    private EventIngestionService ingestionService;
    
    @BeforeEach
    void setUp() {
        // Create services with our fixed clock for predictable testing
        validationService = new EventValidationService(FIXED_CLOCK);
        ingestionService = new EventIngestionService(repository, validationService, FIXED_CLOCK);
        repository.deleteAll();
    }
    
    // ==========================================
    // BASIC INGESTION TESTS
    // ==========================================
    
    @Test
    @DisplayName("New event is accepted and stored")
    void processBatch_newEvent_isAccepted() {
        // Given: a new valid event
        MachineEventRequest request = createValidRequest("E-001");
        BatchEventRequest batch = new BatchEventRequest(List.of(request));
        
        // When: processing the batch
        BatchEventResponse response = ingestionService.processBatch(batch);
        
        // Then: event is accepted
        assertThat(response.getAccepted()).isEqualTo(1);
        assertThat(response.getDeduped()).isEqualTo(0);
        assertThat(response.getUpdated()).isEqualTo(0);
        assertThat(response.getRejected()).isEqualTo(0);
        
        // And: event is in database
        Optional<MachineEvent> saved = repository.findByEventId("E-001");
        assertThat(saved).isPresent();
        assertThat(saved.get().getMachineId()).isEqualTo("M-001");
    }
    
    @Test
    @DisplayName("Multiple new events are all accepted")
    void processBatch_multipleNewEvents_allAccepted() {
        // Given: multiple new events
        List<MachineEventRequest> requests = List.of(
                createValidRequest("E-001"),
                createValidRequest("E-002"),
                createValidRequest("E-003")
        );
        BatchEventRequest batch = new BatchEventRequest(requests);
        
        // When: processing
        BatchEventResponse response = ingestionService.processBatch(batch);
        
        // Then: all accepted
        assertThat(response.getAccepted()).isEqualTo(3);
        assertThat(repository.count()).isEqualTo(3);
    }
    
    @Test
    @DisplayName("ReceivedTime is set by backend, not client")
    void processBatch_receivedTime_setByBackend() {
        // Given: an event (client can't set receivedTime via DTO)
        MachineEventRequest request = createValidRequest("E-001");
        BatchEventRequest batch = new BatchEventRequest(List.of(request));
        
        // When: processing
        ingestionService.processBatch(batch);
        
        // Then: receivedTime matches our fixed clock
        MachineEvent saved = repository.findByEventId("E-001").orElseThrow();
        assertThat(saved.getReceivedTime()).isEqualTo(FIXED_NOW);
    }
    
    // ==========================================
    // DEDUPLICATION TESTS
    // ==========================================
    
    @Nested
    @DisplayName("Deduplication Logic")
    class DeduplicationTests {
        
        @Test
        @DisplayName("Identical duplicate eventId is deduplicated")
        void processBatch_identicalDuplicate_isDeduped() {
            // Given: an event already in database
            MachineEventRequest original = createValidRequest("E-001");
            ingestionService.processBatch(new BatchEventRequest(List.of(original)));
            
            // When: sending identical event again
            MachineEventRequest duplicate = createValidRequest("E-001");
            BatchEventResponse response = ingestionService.processBatch(
                    new BatchEventRequest(List.of(duplicate)));
            
            // Then: it's deduplicated
            assertThat(response.getAccepted()).isEqualTo(0);
            assertThat(response.getDeduped()).isEqualTo(1);
            assertThat(response.getUpdated()).isEqualTo(0);
            
            // And: still only one event in database
            assertThat(repository.count()).isEqualTo(1);
        }
        
        @Test
        @DisplayName("Different payload with newer receivedTime triggers update")
        void processBatch_differentPayloadNewerTime_isUpdated() {
            // Given: an event in database with OLDER receivedTime
            // We directly save to database to control the receivedTime
            Instant oldReceivedTime = FIXED_NOW.minus(Duration.ofHours(1));
            Instant eventTime = FIXED_NOW.minus(Duration.ofMinutes(5));
            
            MachineEvent existingEvent = new MachineEvent(
                    "E-001",
                    eventTime,
                    oldReceivedTime,  // Older receivedTime
                    "M-001",
                    "Line-A",
                    "F01",
                    5000L,
                    5  // Original defect count
            );
            repository.save(existingEvent);
            
            // Verify initial state
            assertThat(repository.findByEventId("E-001")).isPresent();
            assertThat(repository.findByEventId("E-001").get().getDefectCount()).isEqualTo(5);
            
            // When: sending different payload with NEWER receivedTime (FIXED_NOW)
            // The ingestionService uses FIXED_CLOCK, so receivedTime will be FIXED_NOW
            MachineEventRequest updated = createValidRequest("E-001");
            updated.setDefectCount(10); // Different payload
            
            BatchEventResponse response = ingestionService.processBatch(
                    new BatchEventRequest(List.of(updated)));
            
            // Then: it's updated (FIXED_NOW > oldReceivedTime)
            assertThat(response.getAccepted()).isEqualTo(0);
            assertThat(response.getDeduped()).isEqualTo(0);
            assertThat(response.getUpdated()).isEqualTo(1);
            
            // And: database has new value
            MachineEvent saved = repository.findByEventId("E-001").orElseThrow();
            assertThat(saved.getDefectCount()).isEqualTo(10);
            assertThat(saved.getReceivedTime()).isEqualTo(FIXED_NOW);
        }
        
        @Test
        @DisplayName("Different payload with older receivedTime is ignored")
        void processBatch_differentPayloadOlderTime_isIgnored() {
            // Given: an event in database with NEWER receivedTime (FIXED_NOW)
            Instant eventTime = FIXED_NOW.minus(Duration.ofMinutes(5));
            
            MachineEvent existingEvent = new MachineEvent(
                    "E-001",
                    eventTime,
                    FIXED_NOW,  // Newer receivedTime
                    "M-001",
                    "Line-A",
                    "F01",
                    5000L,
                    5  // Original defect count
            );
            repository.save(existingEvent);
            
            // When: sending different payload with OLDER receivedTime
            // Create services with an older clock
            Instant oldReceivedTime = FIXED_NOW.minus(Duration.ofHours(1));
            Clock oldClock = Clock.fixed(oldReceivedTime, ZoneOffset.UTC);
            EventValidationService oldValidationService = new EventValidationService(oldClock);
            EventIngestionService oldIngestionService = new EventIngestionService(
                    repository, oldValidationService, oldClock);
            
            // Create request with eventTime valid for the old clock
            // (must be within 15 minutes of oldClock's "now")
            MachineEventRequest olderEvent = new MachineEventRequest(
                    "E-001",
                    oldReceivedTime.minus(Duration.ofMinutes(5)), // Valid for old clock
                    "M-001",
                    "Line-A",
                    "F01",
                    5000L,
                    99  // Different defect count
            );
            
            BatchEventResponse response = oldIngestionService.processBatch(
                    new BatchEventRequest(List.of(olderEvent)));
            
            // Then: it's ignored (counted as deduped since we keep existing)
            // oldReceivedTime < FIXED_NOW, so update is rejected
            assertThat(response.getDeduped()).isEqualTo(1);
            assertThat(response.getUpdated()).isEqualTo(0);
            
            // And: database still has original value
            MachineEvent saved = repository.findByEventId("E-001").orElseThrow();
            assertThat(saved.getDefectCount()).isEqualTo(5);
            assertThat(saved.getReceivedTime()).isEqualTo(FIXED_NOW);
        }
        
        @Test
        @DisplayName("Duplicate eventIds within same batch keeps last occurrence")
        void processBatch_duplicatesInSameBatch_keepsLast() {
            // Given: batch with duplicate eventIds
            MachineEventRequest first = createValidRequest("E-001");
            first.setDefectCount(1);
            
            MachineEventRequest second = createValidRequest("E-001");
            second.setDefectCount(2);
            
            MachineEventRequest third = createValidRequest("E-001");
            third.setDefectCount(3); // Last one should be kept
            
            BatchEventRequest batch = new BatchEventRequest(List.of(first, second, third));
            
            // When: processing
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            // Then: only one event accepted (last occurrence)
            assertThat(response.getAccepted()).isEqualTo(1);
            assertThat(repository.count()).isEqualTo(1);
            
            // And: it has the last value
            MachineEvent saved = repository.findByEventId("E-001").orElseThrow();
            assertThat(saved.getDefectCount()).isEqualTo(3);
        }
    }
    
    // ==========================================
    // VALIDATION REJECTION TESTS
    // ==========================================
    
    @Nested
    @DisplayName("Validation Rejections")
    class ValidationRejectionTests {
        
        @Test
        @DisplayName("Invalid duration is rejected")
        void processBatch_invalidDuration_isRejected() {
            // Given: event with negative duration
            MachineEventRequest request = createValidRequest("E-001");
            request.setDurationMs(-100L);
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            // When: processing
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            // Then: rejected
            assertThat(response.getRejected()).isEqualTo(1);
            assertThat(response.getAccepted()).isEqualTo(0);
            assertThat(response.getRejectionDetails()).hasSize(1);
            assertThat(response.getRejectionDetails().get(0).getEventId()).isEqualTo("E-001");
            assertThat(response.getRejectionDetails().get(0).getReason())
                    .contains("durationMs must be >= 0");
            
            // And: nothing in database
            assertThat(repository.count()).isEqualTo(0);
        }
        
        @Test
        @DisplayName("Future eventTime is rejected")
        void processBatch_futureEventTime_isRejected() {
            // Given: event with time too far in future (> 15 minutes from FIXED_NOW)
            MachineEventRequest request = createValidRequest("E-001");
            request.setEventTime(FIXED_NOW.plus(Duration.ofHours(1)));
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            // When: processing
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            // Then: rejected
            assertThat(response.getRejected()).isEqualTo(1);
            assertThat(response.getRejectionDetails().get(0).getReason())
                    .contains("15 minutes in the future");
        }
        
        @Test
        @DisplayName("Mix of valid and invalid events processes correctly")
        void processBatch_mixedValidInvalid_processesCorrectly() {
            // Given: mix of valid and invalid events
            MachineEventRequest valid1 = createValidRequest("E-001");
            
            MachineEventRequest invalid1 = createValidRequest("E-002");
            invalid1.setDurationMs(-1L);
            
            MachineEventRequest valid2 = createValidRequest("E-003");
            
            MachineEventRequest invalid2 = createValidRequest("E-004");
            invalid2.setEventTime(FIXED_NOW.plus(Duration.ofHours(2)));
            
            BatchEventRequest batch = new BatchEventRequest(
                    List.of(valid1, invalid1, valid2, invalid2));
            
            // When: processing
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            // Then: valid events accepted, invalid rejected
            assertThat(response.getAccepted()).isEqualTo(2);
            assertThat(response.getRejected()).isEqualTo(2);
            
            // And: only valid events in database
            assertThat(repository.count()).isEqualTo(2);
            assertThat(repository.existsByEventId("E-001")).isTrue();
            assertThat(repository.existsByEventId("E-002")).isFalse();
            assertThat(repository.existsByEventId("E-003")).isTrue();
            assertThat(repository.existsByEventId("E-004")).isFalse();
        }
    }
    
    // ==========================================
    // SPECIAL CASES TESTS
    // ==========================================
    
    @Nested
    @DisplayName("Special Cases")
    class SpecialCasesTests {
        
        @Test
        @DisplayName("defectCount = -1 is stored (not rejected)")
        void processBatch_defectCountMinusOne_isAccepted() {
            // Given: event with defectCount = -1
            MachineEventRequest request = createValidRequest("E-001");
            request.setDefectCount(-1);
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            // When: processing
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            // Then: accepted (not validation error)
            assertThat(response.getAccepted()).isEqualTo(1);
            assertThat(response.getRejected()).isEqualTo(0);
            
            // And: stored with -1 value
            MachineEvent saved = repository.findByEventId("E-001").orElseThrow();
            assertThat(saved.getDefectCount()).isEqualTo(-1);
        }
        
        @Test
        @DisplayName("Empty batch returns zero counts")
        void processBatch_emptyBatch_returnsZeroCounts() {
            // Given: empty batch
            BatchEventRequest batch = new BatchEventRequest(new ArrayList<>());
            
            // When: processing
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            // Then: all counts are zero
            assertThat(response.getAccepted()).isEqualTo(0);
            assertThat(response.getDeduped()).isEqualTo(0);
            assertThat(response.getUpdated()).isEqualTo(0);
            assertThat(response.getRejected()).isEqualTo(0);
        }
        
        @Test
        @DisplayName("Duration at exactly 6 hours is accepted")
        void processBatch_durationExactlySixHours_isAccepted() {
            // Given: event with duration exactly at max
            MachineEventRequest request = createValidRequest("E-001");
            request.setDurationMs(Duration.ofHours(6).toMillis());
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            // When: processing
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            // Then: accepted
            assertThat(response.getAccepted()).isEqualTo(1);
        }
        
        @Test
        @DisplayName("Duration just over 6 hours is rejected")
        void processBatch_durationOverSixHours_isRejected() {
            // Given: event with duration just over max
            MachineEventRequest request = createValidRequest("E-001");
            request.setDurationMs(Duration.ofHours(6).toMillis() + 1);
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            // When: processing
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            // Then: rejected
            assertThat(response.getRejected()).isEqualTo(1);
        }
        
        @Test
        @DisplayName("All fields are preserved correctly in entity")
        void processBatch_allFields_preservedCorrectly() {
            // Given: event with specific values
            Instant eventTime = FIXED_NOW.minus(Duration.ofMinutes(5));
            MachineEventRequest request = new MachineEventRequest(
                    "E-001",
                    eventTime,
                    "M-123",
                    "Line-Alpha",
                    "Factory-Beta",
                    12345L,
                    42
            );
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            // When: processing
            ingestionService.processBatch(batch);
            
            // Then: all fields match
            MachineEvent saved = repository.findByEventId("E-001").orElseThrow();
            assertThat(saved.getEventId()).isEqualTo("E-001");
            assertThat(saved.getEventTime()).isEqualTo(eventTime);
            assertThat(saved.getReceivedTime()).isEqualTo(FIXED_NOW);
            assertThat(saved.getMachineId()).isEqualTo("M-123");
            assertThat(saved.getLineId()).isEqualTo("Line-Alpha");
            assertThat(saved.getFactoryId()).isEqualTo("Factory-Beta");
            assertThat(saved.getDurationMs()).isEqualTo(12345L);
            assertThat(saved.getDefectCount()).isEqualTo(42);
        }
    }
    
    // ==========================================
    // HELPER METHODS
    // ==========================================
    
    /**
     * Creates a valid request for testing.
     * Uses eventTime that is 5 minutes before FIXED_NOW (valid for our fixed clock).
     */
    private MachineEventRequest createValidRequest(String eventId) {
        return new MachineEventRequest(
                eventId,
                FIXED_NOW.minus(Duration.ofMinutes(5)), // 5 minutes before FIXED_NOW
                "M-001",
                "Line-A",
                "F01",
                5000L,
                3
        );
    }
}