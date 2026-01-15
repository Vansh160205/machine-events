package com.example.machine_events.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.example.machine_events.dto.MachineEventRequest;

/**
 * Unit tests for EventValidationService.
 * 
 * WHY unit tests (not integration tests)?
 * - Fast execution (no Spring context needed)
 * - Isolated testing of validation logic
 * - Easy to test edge cases and boundary conditions
 * 
 * TEST ORGANIZATION:
 * - Nested classes group related tests
 * - Clear naming: method_scenario_expectedResult
 * - Each test verifies one specific behavior
 */
class EventValidationServiceTest {
    
    // Fixed time for predictable testing
    private static final Instant FIXED_NOW = Instant.parse("2026-01-15T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    
    private EventValidationService validationService;
    
    @BeforeEach
    void setUp() {
        // Use fixed clock for all tests
        validationService = new EventValidationService(FIXED_CLOCK);
    }
    
    // ==========================================
    // VALID EVENT TESTS
    // ==========================================
    
    @Test
    @DisplayName("Valid event passes all validations")
    void validate_validEvent_returnsValid() {
        // Given: a completely valid event
        MachineEventRequest request = createValidRequest();
        
        // When: validating
        ValidationResult result = validationService.validate(request);
        
        // Then: validation passes
        assertThat(result.isValid()).isTrue();
        assertThat(result.getReason()).isNull();
    }
    
    @Test
    @DisplayName("Event with defectCount = -1 is valid")
    void validate_defectCountMinusOne_isValid() {
        // Given: event with special -1 defect count
        MachineEventRequest request = createValidRequest();
        request.setDefectCount(-1);
        
        // When: validating
        ValidationResult result = validationService.validate(request);
        
        // Then: validation passes (-1 is valid, just excluded from stats)
        assertThat(result.isValid()).isTrue();
    }
    
    @Test
    @DisplayName("Event with zero duration is valid")
    void validate_zeroDuration_isValid() {
        // Given: event with zero duration
        MachineEventRequest request = createValidRequest();
        request.setDurationMs(0L);
        
        // When: validating
        ValidationResult result = validationService.validate(request);
        
        // Then: validation passes (0 is the minimum allowed)
        assertThat(result.isValid()).isTrue();
    }
    
    @Test
    @DisplayName("Event with exactly 6 hour duration is valid")
    void validate_exactlyMaxDuration_isValid() {
        // Given: event with exactly 6 hours duration
        MachineEventRequest request = createValidRequest();
        request.setDurationMs(EventValidationService.MAX_DURATION_MS);
        
        // When: validating
        ValidationResult result = validationService.validate(request);
        
        // Then: validation passes (6 hours is the maximum allowed)
        assertThat(result.isValid()).isTrue();
    }
    
    // ==========================================
    // DURATION VALIDATION TESTS
    // ==========================================
    
    @Nested
    @DisplayName("Duration Validation")
    class DurationValidation {
        
        @Test
        @DisplayName("Negative duration is rejected")
        void validate_negativeDuration_returnsInvalid() {
            // Given: event with negative duration
            MachineEventRequest request = createValidRequest();
            request.setDurationMs(-1L);
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails with clear message
            assertThat(result.isInvalid()).isTrue();
            assertThat(result.getReason()).contains("durationMs must be >= 0");
            assertThat(result.getReason()).contains("-1");
        }
        
        @Test
        @DisplayName("Duration exceeding 6 hours is rejected")
        void validate_durationExceedsSixHours_returnsInvalid() {
            // Given: event with duration > 6 hours
            long sevenHoursMs = Duration.ofHours(7).toMillis();
            MachineEventRequest request = createValidRequest();
            request.setDurationMs(sevenHoursMs);
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails with clear message
            assertThat(result.isInvalid()).isTrue();
            assertThat(result.getReason()).contains("durationMs must be <=");
            assertThat(result.getReason()).contains("6 hours");
        }
        
        @Test
        @DisplayName("Duration just over 6 hours is rejected")
        void validate_durationJustOverMax_returnsInvalid() {
            // Given: event with duration = 6 hours + 1 ms
            long justOverMax = EventValidationService.MAX_DURATION_MS + 1;
            MachineEventRequest request = createValidRequest();
            request.setDurationMs(justOverMax);
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails (boundary test)
            assertThat(result.isInvalid()).isTrue();
        }
        
        @Test
        @DisplayName("Very large negative duration is rejected")
        void validate_veryLargeNegativeDuration_returnsInvalid() {
            // Given: event with very large negative duration
            MachineEventRequest request = createValidRequest();
            request.setDurationMs(Long.MIN_VALUE);
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails
            assertThat(result.isInvalid()).isTrue();
            assertThat(result.getReason()).contains("durationMs must be >= 0");
        }
    }
    
    // ==========================================
    // EVENT TIME VALIDATION TESTS
    // ==========================================
    
    @Nested
    @DisplayName("Event Time Validation")
    class EventTimeValidation {
        
        @Test
        @DisplayName("Event time in the past is valid")
        void validate_eventTimeInPast_isValid() {
            // Given: event time 1 hour in the past
            MachineEventRequest request = createValidRequest();
            request.setEventTime(FIXED_NOW.minus(Duration.ofHours(1)));
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation passes
            assertThat(result.isValid()).isTrue();
        }
        
        @Test
        @DisplayName("Event time exactly now is valid")
        void validate_eventTimeExactlyNow_isValid() {
            // Given: event time exactly at current time
            MachineEventRequest request = createValidRequest();
            request.setEventTime(FIXED_NOW);
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation passes
            assertThat(result.isValid()).isTrue();
        }
        
        @Test
        @DisplayName("Event time 14 minutes in future is valid")
        void validate_eventTime14MinutesInFuture_isValid() {
            // Given: event time 14 minutes in the future (within tolerance)
            MachineEventRequest request = createValidRequest();
            request.setEventTime(FIXED_NOW.plus(Duration.ofMinutes(14)));
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation passes
            assertThat(result.isValid()).isTrue();
        }
        
        @Test
        @DisplayName("Event time exactly 15 minutes in future is valid")
        void validate_eventTimeExactly15MinutesInFuture_isValid() {
            // Given: event time exactly 15 minutes in the future (boundary)
            MachineEventRequest request = createValidRequest();
            request.setEventTime(FIXED_NOW.plus(Duration.ofMinutes(15)));
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation passes (boundary is inclusive)
            assertThat(result.isValid()).isTrue();
        }
        
        @Test
        @DisplayName("Event time 16 minutes in future is rejected")
        void validate_eventTime16MinutesInFuture_returnsInvalid() {
            // Given: event time 16 minutes in the future (over tolerance)
            MachineEventRequest request = createValidRequest();
            request.setEventTime(FIXED_NOW.plus(Duration.ofMinutes(16)));
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails
            assertThat(result.isInvalid()).isTrue();
            assertThat(result.getReason()).contains("15 minutes in the future");
        }
        
        @Test
        @DisplayName("Event time 1 hour in future is rejected")
        void validate_eventTimeOneHourInFuture_returnsInvalid() {
            // Given: event time 1 hour in the future
            MachineEventRequest request = createValidRequest();
            request.setEventTime(FIXED_NOW.plus(Duration.ofHours(1)));
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails with descriptive message
            assertThat(result.isInvalid()).isTrue();
            assertThat(result.getReason()).contains("eventTime cannot be more than 15 minutes");
        }
        
        @Test
        @DisplayName("Event time 1 day in future is rejected")
        void validate_eventTimeOneDayInFuture_returnsInvalid() {
            // Given: event time 1 day in the future
            MachineEventRequest request = createValidRequest();
            request.setEventTime(FIXED_NOW.plus(Duration.ofDays(1)));
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails
            assertThat(result.isInvalid()).isTrue();
        }
        
        @Test
        @DisplayName("Event time just over 15 minutes in future is rejected")
        void validate_eventTimeJustOverTolerance_returnsInvalid() {
            // Given: event time 15 minutes + 1 second in the future
            MachineEventRequest request = createValidRequest();
            request.setEventTime(FIXED_NOW.plus(Duration.ofMinutes(15)).plus(Duration.ofSeconds(1)));
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails (boundary test)
            assertThat(result.isInvalid()).isTrue();
        }
    }
    
    // ==========================================
    // NULL HANDLING TESTS
    // ==========================================
    
    @Nested
    @DisplayName("Null Handling")
    class NullHandling {
        
        @Test
        @DisplayName("Null request is rejected")
        void validate_nullRequest_returnsInvalid() {
            // When: validating null request
            ValidationResult result = validationService.validate(null);
            
            // Then: validation fails with clear message
            assertThat(result.isInvalid()).isTrue();
            assertThat(result.getReason()).contains("null");
        }
        
        @Test
        @DisplayName("Null durationMs is rejected")
        void validate_nullDuration_returnsInvalid() {
            // Given: request with null duration
            MachineEventRequest request = createValidRequest();
            request.setDurationMs(null);
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails
            assertThat(result.isInvalid()).isTrue();
            assertThat(result.getReason()).contains("durationMs");
        }
        
        @Test
        @DisplayName("Null eventTime is rejected")
        void validate_nullEventTime_returnsInvalid() {
            // Given: request with null event time
            MachineEventRequest request = createValidRequest();
            request.setEventTime(null);
            
            // When: validating
            ValidationResult result = validationService.validate(request);
            
            // Then: validation fails
            assertThat(result.isInvalid()).isTrue();
            assertThat(result.getReason()).contains("eventTime");
        }
    }
    
    // ==========================================
    // VALIDATION RESULT TESTS
    // ==========================================
    
    @Nested
    @DisplayName("ValidationResult Behavior")
    class ValidationResultTests {
        
        @Test
        @DisplayName("Valid result has no reason")
        void validResult_hasNoReason() {
            ValidationResult result = ValidationResult.valid();
            
            assertThat(result.isValid()).isTrue();
            assertThat(result.isInvalid()).isFalse();
            assertThat(result.getReason()).isNull();
        }
        
        @Test
        @DisplayName("Invalid result has reason")
        void invalidResult_hasReason() {
            String reason = "Something went wrong";
            ValidationResult result = ValidationResult.invalid(reason);
            
            assertThat(result.isValid()).isFalse();
            assertThat(result.isInvalid()).isTrue();
            assertThat(result.getReason()).isEqualTo(reason);
        }
        
        @Test
        @DisplayName("Valid results are same instance (singleton)")
        void validResult_isSingleton() {
            ValidationResult result1 = ValidationResult.valid();
            ValidationResult result2 = ValidationResult.valid();
            
            // Same instance for memory efficiency
            assertThat(result1).isSameAs(result2);
        }
    }
    
    // ==========================================
    // HELPER METHODS
    // ==========================================
    
    /**
     * Creates a valid request for testing.
     * All fields are set to valid values.
     * Tests modify specific fields to test validation rules.
     */
    private MachineEventRequest createValidRequest() {
        MachineEventRequest request = new MachineEventRequest();
        request.setEventId("E-001");
        request.setEventTime(FIXED_NOW.minus(Duration.ofMinutes(5))); // 5 minutes ago
        request.setMachineId("M-001");
        request.setLineId("Line-A");
        request.setFactoryId("F01");
        request.setDurationMs(5000L); // 5 seconds
        request.setDefectCount(3);
        return request;
    }
}