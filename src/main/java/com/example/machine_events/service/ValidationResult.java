package com.example.machine_events.service;

/**
 * Represents the result of validating a single event.
 * 
 * WHY a dedicated class instead of just throwing exceptions?
 * 1. Batch processing: we need to continue processing other events
 * 2. Aggregated response: collect all rejections, not just first
 * 3. Performance: exceptions are expensive to create/throw
 * 4. Clarity: explicit valid/invalid states with reasons
 * 
 * WHY immutable?
 * - Thread-safe without synchronization
 * - No accidental modification after creation
 * - Easier to reason about
 */
public final class ValidationResult {
    
    private final boolean valid;
    private final String reason;
    
    // ==========================================
    // STATIC FACTORY METHODS
    // ==========================================
    
    /**
     * Singleton for valid result.
     * WHY singleton? All valid results are identical, no need to create new objects.
     */
    private static final ValidationResult VALID = new ValidationResult(true, null);
    
    /**
     * Returns a valid result.
     * Use this instead of constructor for valid events.
     */
    public static ValidationResult valid() {
        return VALID;
    }
    
    /**
     * Returns an invalid result with the given reason.
     * 
     * @param reason human-readable explanation of why validation failed
     * @return invalid ValidationResult
     */
    public static ValidationResult invalid(String reason) {
        return new ValidationResult(false, reason);
    }
    
    // ==========================================
    // CONSTRUCTOR
    // ==========================================
    
    /**
     * Private constructor - use static factory methods.
     * WHY private? Enforces use of valid() and invalid() methods.
     */
    private ValidationResult(boolean valid, String reason) {
        this.valid = valid;
        this.reason = reason;
    }
    
    // ==========================================
    // ACCESSORS
    // ==========================================
    
    public boolean isValid() {
        return valid;
    }
    
    /**
     * Returns true if validation failed.
     * WHY this method? More readable in conditionals:
     *   if (result.isInvalid()) { ... }
     */
    public boolean isInvalid() {
        return !valid;
    }
    
    public String getReason() {
        return reason;
    }
    
    @Override
    public String toString() {
        return valid ? "ValidationResult{VALID}" : 
                       "ValidationResult{INVALID: " + reason + "}";
    }
}