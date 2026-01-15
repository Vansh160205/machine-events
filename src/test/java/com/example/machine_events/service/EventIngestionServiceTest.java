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
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class EventIngestionServiceTest {
    
    @Autowired
    private MachineEventRepository repository;
    
    @Autowired
    private EventPersistenceHelper persistenceHelper;
    
    private static final Instant FIXED_NOW = Instant.parse("2026-01-15T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    
    private EventValidationService validationService;
    private EventIngestionService ingestionService;
    
    @BeforeEach
    void setUp() {
        validationService = new EventValidationService(FIXED_CLOCK);
        ingestionService = new EventIngestionService(
                repository, validationService, persistenceHelper, FIXED_CLOCK);
        repository.deleteAll();
    }
    
    // ==========================================
    // BASIC INGESTION TESTS
    // ==========================================
    
    @Test
    @DisplayName("New event is accepted and stored")
    void processBatch_newEvent_isAccepted() {
        MachineEventRequest request = createValidRequest("E-001");
        BatchEventRequest batch = new BatchEventRequest(List.of(request));
        
        BatchEventResponse response = ingestionService.processBatch(batch);
        
        assertThat(response.getAccepted()).isEqualTo(1);
        assertThat(response.getDeduped()).isEqualTo(0);
        assertThat(response.getUpdated()).isEqualTo(0);
        assertThat(response.getRejected()).isEqualTo(0);
        
        Optional<MachineEvent> saved = repository.findByEventId("E-001");
        assertThat(saved).isPresent();
        assertThat(saved.get().getMachineId()).isEqualTo("M-001");
    }
    
    @Test
    @DisplayName("Multiple new events are all accepted")
    void processBatch_multipleNewEvents_allAccepted() {
        List<MachineEventRequest> requests = List.of(
                createValidRequest("E-001"),
                createValidRequest("E-002"),
                createValidRequest("E-003")
        );
        BatchEventRequest batch = new BatchEventRequest(requests);
        
        BatchEventResponse response = ingestionService.processBatch(batch);
        
        assertThat(response.getAccepted()).isEqualTo(3);
        assertThat(repository.count()).isEqualTo(3);
    }
    
    @Test
    @DisplayName("ReceivedTime is set by backend, not client")
    void processBatch_receivedTime_setByBackend() {
        MachineEventRequest request = createValidRequest("E-001");
        BatchEventRequest batch = new BatchEventRequest(List.of(request));
        
        ingestionService.processBatch(batch);
        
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
            MachineEventRequest original = createValidRequest("E-001");
            ingestionService.processBatch(new BatchEventRequest(List.of(original)));
            
            MachineEventRequest duplicate = createValidRequest("E-001");
            BatchEventResponse response = ingestionService.processBatch(
                    new BatchEventRequest(List.of(duplicate)));
            
            assertThat(response.getAccepted()).isEqualTo(0);
            assertThat(response.getDeduped()).isEqualTo(1);
            assertThat(response.getUpdated()).isEqualTo(0);
            assertThat(repository.count()).isEqualTo(1);
        }
        
        @Test
        @DisplayName("Different payload with newer receivedTime triggers update")
        void processBatch_differentPayloadNewerTime_isUpdated() {
            Instant oldReceivedTime = FIXED_NOW.minus(Duration.ofHours(1));
            Instant eventTime = FIXED_NOW.minus(Duration.ofMinutes(5));
            
            MachineEvent existingEvent = new MachineEvent(
                    "E-001", eventTime, oldReceivedTime,
                    "M-001", "Line-A", "F01", 5000L, 5
            );
            repository.save(existingEvent);
            
            assertThat(repository.findByEventId("E-001").get().getDefectCount()).isEqualTo(5);
            
            MachineEventRequest updated = createValidRequest("E-001");
            updated.setDefectCount(10);
            
            BatchEventResponse response = ingestionService.processBatch(
                    new BatchEventRequest(List.of(updated)));
            
            assertThat(response.getAccepted()).isEqualTo(0);
            assertThat(response.getDeduped()).isEqualTo(0);
            assertThat(response.getUpdated()).isEqualTo(1);
            
            MachineEvent saved = repository.findByEventId("E-001").orElseThrow();
            assertThat(saved.getDefectCount()).isEqualTo(10);
            assertThat(saved.getReceivedTime()).isEqualTo(FIXED_NOW);
        }
        
        @Test
        @DisplayName("Different payload with older receivedTime is ignored")
        void processBatch_differentPayloadOlderTime_isIgnored() {
            Instant eventTime = FIXED_NOW.minus(Duration.ofMinutes(5));
            
            MachineEvent existingEvent = new MachineEvent(
                    "E-001", eventTime, FIXED_NOW,
                    "M-001", "Line-A", "F01", 5000L, 5
            );
            repository.save(existingEvent);
            
            Instant oldReceivedTime = FIXED_NOW.minus(Duration.ofHours(1));
            Clock oldClock = Clock.fixed(oldReceivedTime, ZoneOffset.UTC);
            EventValidationService oldValidationService = new EventValidationService(oldClock);
            EventIngestionService oldIngestionService = new EventIngestionService(
                    repository, oldValidationService, persistenceHelper, oldClock);
            
            MachineEventRequest olderEvent = new MachineEventRequest(
                    "E-001",
                    oldReceivedTime.minus(Duration.ofMinutes(5)),
                    "M-001", "Line-A", "F01", 5000L, 99
            );
            
            BatchEventResponse response = oldIngestionService.processBatch(
                    new BatchEventRequest(List.of(olderEvent)));
            
            assertThat(response.getDeduped()).isEqualTo(1);
            assertThat(response.getUpdated()).isEqualTo(0);
            
            MachineEvent saved = repository.findByEventId("E-001").orElseThrow();
            assertThat(saved.getDefectCount()).isEqualTo(5);
            assertThat(saved.getReceivedTime()).isEqualTo(FIXED_NOW);
        }
        
        @Test
        @DisplayName("Duplicate eventIds within same batch keeps last occurrence")
        void processBatch_duplicatesInSameBatch_keepsLast() {
            MachineEventRequest first = createValidRequest("E-001");
            first.setDefectCount(1);
            
            MachineEventRequest second = createValidRequest("E-001");
            second.setDefectCount(2);
            
            MachineEventRequest third = createValidRequest("E-001");
            third.setDefectCount(3);
            
            BatchEventRequest batch = new BatchEventRequest(List.of(first, second, third));
            
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            assertThat(response.getAccepted()).isEqualTo(1);
            assertThat(repository.count()).isEqualTo(1);
            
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
            MachineEventRequest request = createValidRequest("E-001");
            request.setDurationMs(-100L);
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            assertThat(response.getRejected()).isEqualTo(1);
            assertThat(response.getAccepted()).isEqualTo(0);
            assertThat(response.getRejectionDetails()).hasSize(1);
            assertThat(response.getRejectionDetails().get(0).getEventId()).isEqualTo("E-001");
            assertThat(response.getRejectionDetails().get(0).getReason())
                    .contains("durationMs must be >= 0");
            assertThat(repository.count()).isEqualTo(0);
        }
        
        @Test
        @DisplayName("Future eventTime is rejected")
        void processBatch_futureEventTime_isRejected() {
            MachineEventRequest request = createValidRequest("E-001");
            request.setEventTime(FIXED_NOW.plus(Duration.ofHours(1)));
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            assertThat(response.getRejected()).isEqualTo(1);
            assertThat(response.getRejectionDetails().get(0).getReason())
                    .contains("15 minutes in the future");
        }
        
        @Test
        @DisplayName("Mix of valid and invalid events processes correctly")
        void processBatch_mixedValidInvalid_processesCorrectly() {
            MachineEventRequest valid1 = createValidRequest("E-001");
            
            MachineEventRequest invalid1 = createValidRequest("E-002");
            invalid1.setDurationMs(-1L);
            
            MachineEventRequest valid2 = createValidRequest("E-003");
            
            MachineEventRequest invalid2 = createValidRequest("E-004");
            invalid2.setEventTime(FIXED_NOW.plus(Duration.ofHours(2)));
            
            BatchEventRequest batch = new BatchEventRequest(
                    List.of(valid1, invalid1, valid2, invalid2));
            
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            assertThat(response.getAccepted()).isEqualTo(2);
            assertThat(response.getRejected()).isEqualTo(2);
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
            MachineEventRequest request = createValidRequest("E-001");
            request.setDefectCount(-1);
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            assertThat(response.getAccepted()).isEqualTo(1);
            assertThat(response.getRejected()).isEqualTo(0);
            
            MachineEvent saved = repository.findByEventId("E-001").orElseThrow();
            assertThat(saved.getDefectCount()).isEqualTo(-1);
        }
        
        @Test
        @DisplayName("Empty batch returns zero counts")
        void processBatch_emptyBatch_returnsZeroCounts() {
            BatchEventRequest batch = new BatchEventRequest(new ArrayList<>());
            
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            assertThat(response.getAccepted()).isEqualTo(0);
            assertThat(response.getDeduped()).isEqualTo(0);
            assertThat(response.getUpdated()).isEqualTo(0);
            assertThat(response.getRejected()).isEqualTo(0);
        }
        
        @Test
        @DisplayName("Duration at exactly 6 hours is accepted")
        void processBatch_durationExactlySixHours_isAccepted() {
            MachineEventRequest request = createValidRequest("E-001");
            request.setDurationMs(Duration.ofHours(6).toMillis());
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            assertThat(response.getAccepted()).isEqualTo(1);
        }
        
        @Test
        @DisplayName("Duration just over 6 hours is rejected")
        void processBatch_durationOverSixHours_isRejected() {
            MachineEventRequest request = createValidRequest("E-001");
            request.setDurationMs(Duration.ofHours(6).toMillis() + 1);
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            BatchEventResponse response = ingestionService.processBatch(batch);
            
            assertThat(response.getRejected()).isEqualTo(1);
        }
        
        @Test
        @DisplayName("All fields are preserved correctly in entity")
        void processBatch_allFields_preservedCorrectly() {
            Instant eventTime = FIXED_NOW.minus(Duration.ofMinutes(5));
            MachineEventRequest request = new MachineEventRequest(
                    "E-001", eventTime,
                    "M-123", "Line-Alpha", "Factory-Beta",
                    12345L, 42
            );
            BatchEventRequest batch = new BatchEventRequest(List.of(request));
            
            ingestionService.processBatch(batch);
            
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
    
    private MachineEventRequest createValidRequest(String eventId) {
        return new MachineEventRequest(
                eventId,
                FIXED_NOW.minus(Duration.ofMinutes(5)),
                "M-001", "Line-A", "F01",
                5000L, 3
        );
    }
}