package com.example.machine_events.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.example.machine_events.dto.MachineEventRequest;

/**
 * Service for validating machine events against business rules.
 * 
 * VALIDATION RULES (from requirements):
 * 1. durationMs must be >= 0
 * 2. durationMs must be <= 6 hours (21,600,000 ms)
 * 3. eventTime must not be more than 15 minutes in the future
 * 
 * DESIGN DECISIONS:
 * 
 * 1. WHY inject Clock?
 *    - Allows testing with fixed/controlled time
 *    - Production uses system clock
 *    - Tests can verify future-time logic reliably
 * 
 * 2. WHY constants for thresholds?
 *    - Self-documenting code
 *    - Easy to modify if requirements change
 *    - Single source of truth
 * 
 * 3. WHY return ValidationResult instead of throwing?
 *    - Batch processing needs to continue on validation failures
 *    - Collect all rejection reasons, not just first
 *    - More efficient than exception handling
 */
@Service
public class EventValidationService {
    
    private static final Logger log = LoggerFactory.getLogger(EventValidationService.class);
    
    // ==========================================
    // VALIDATION CONSTANTS
    // ==========================================
    
    /**
     * Maximum allowed duration: 6 hours in milliseconds.
     * 6 hours * 60 minutes * 60 seconds * 1000 ms = 21,600,000 ms
     */
    public static final long MAX_DURATION_MS = Duration.ofHours(6).toMillis();
    
    /**
     * Minimum allowed duration: 0 ms.
     * Negative durations are physically impossible.
     */
    public static final long MIN_DURATION_MS = 0;
    
    /**
     * Maximum allowed future time: 15 minutes.
     * Events slightly in the future are OK (clock drift), but not too far.
     */
    public static final Duration MAX_FUTURE_TOLERANCE = Duration.ofMinutes(15);
    
    // ==========================================
    // DEPENDENCIES
    // ==========================================
    
    /**
     * Clock for getting current time.
     * WHY not just Instant.now()?
     * - Testability: tests can inject fixed clock
     * - Consistency: all time checks use same clock
     */
    private final Clock clock;
    
    // ==========================================
    // CONSTRUCTOR
    // ==========================================
    
    /**
     * Constructor with clock injection.
     * 
     * WHY not @Autowired on field?
     * - Constructor injection is preferred (explicit dependencies)
     * - Easier to test (pass mock in constructor)
     * - Immutable after construction
     */
    public EventValidationService(Clock clock) {
        this.clock = clock;
    }
    
    // ==========================================
    // PUBLIC VALIDATION METHOD
    // ==========================================
    
    /**
     * Validates a machine event against all business rules.
     * 
     * Checks are performed in order of:
     * 1. Required field presence (should be caught by DTO validation, but defensive)
     * 2. Duration range
     * 3. Event time not too far in future
     * 
     * @param request the event to validate
     * @return ValidationResult indicating valid or invalid with reason
     */
    public ValidationResult validate(MachineEventRequest request) {
        // Defensive null check (should not happen if DTO validation works)
        if (request == null) {
            return ValidationResult.invalid("Event request is null");
        }
        
        // Validate duration range
        ValidationResult durationResult = validateDuration(request);
        if (durationResult.isInvalid()) {
            return durationResult;
        }
        
        // Validate event time not too far in future
        ValidationResult eventTimeResult = validateEventTime(request);
        if (eventTimeResult.isInvalid()) {
            return eventTimeResult;
        }
        
        // All validations passed
        log.debug("Event {} passed validation", request.getEventId());
        return ValidationResult.valid();
    }
    
    // ==========================================
    // PRIVATE VALIDATION METHODS
    // ==========================================
    
    /**
     * Validates that durationMs is within allowed range [0, 6 hours].
     * 
     * WHY this range?
     * - Negative duration is physically impossible
     * - > 6 hours suggests data error or stuck process
     */
    private ValidationResult validateDuration(MachineEventRequest request) {
        Long durationMs = request.getDurationMs();
        
        // Null check (should be caught by @NotNull, but defensive)
        if (durationMs == null) {
            return ValidationResult.invalid("durationMs is required");
        }
        
        // Check minimum (must be >= 0)
        if (durationMs < MIN_DURATION_MS) {
            String reason = String.format(
                    "durationMs must be >= 0, got %d", durationMs);
            log.debug("Validation failed for event {}: {}", 
                    request.getEventId(), reason);
            return ValidationResult.invalid(reason);
        }
        
        // Check maximum (must be <= 6 hours)
        if (durationMs > MAX_DURATION_MS) {
            String reason = String.format(
                    "durationMs must be <= %d (6 hours), got %d", 
                    MAX_DURATION_MS, durationMs);
            log.debug("Validation failed for event {}: {}", 
                    request.getEventId(), reason);
            return ValidationResult.invalid(reason);
        }
        
        return ValidationResult.valid();
    }
    
    /**
     * Validates that eventTime is not more than 15 minutes in the future.
     * 
     * WHY allow some future tolerance?
     * - Clock drift between machines is normal
     * - Network delays can cause slight timestamp differences
     * - 15 minutes is generous but catches obvious errors
     * 
     * WHY reject far-future events?
     * - Likely data entry errors
     * - Could skew statistics for future periods
     * - Indicates source system issues
     */
    private ValidationResult validateEventTime(MachineEventRequest request) {
        Instant eventTime = request.getEventTime();
        
        // Null check (should be caught by @NotNull, but defensive)
        if (eventTime == null) {
            return ValidationResult.invalid("eventTime is required");
        }
        
        // Calculate the maximum allowed event time
        Instant now = Instant.now(clock);
        Instant maxAllowedTime = now.plus(MAX_FUTURE_TOLERANCE);
        
        // Check if event time is too far in future
        if (eventTime.isAfter(maxAllowedTime)) {
            String reason = String.format(
                    "eventTime cannot be more than 15 minutes in the future. " +
                    "Event time: %s, Current time: %s", eventTime, now);
            log.debug("Validation failed for event {}: {}", 
                    request.getEventId(), reason);
            return ValidationResult.invalid(reason);
        }
        
        return ValidationResult.valid();
    }
    
    // ==========================================
    // HELPER METHODS FOR EXTERNAL USE
    // ==========================================
    
    /**
     * Returns the maximum allowed duration in human-readable format.
     * Useful for error messages and documentation.
     */
    public static String getMaxDurationDescription() {
        return "6 hours (" + MAX_DURATION_MS + " ms)";
    }
    
    /**
     * Returns the maximum future tolerance in human-readable format.
     */
    public static String getMaxFutureToleranceDescription() {
        return MAX_FUTURE_TOLERANCE.toMinutes() + " minutes";
    }
}