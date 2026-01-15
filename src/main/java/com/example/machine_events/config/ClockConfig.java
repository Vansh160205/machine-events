package com.example.machine_events.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration for time-related beans.
 * 
 * WHY a separate config for Clock?
 * - Centralizes time-related configuration
 * - Makes it obvious how to override for testing
 * - Could add timezone configuration here if needed
 */
@Configuration
public class ClockConfig {
    
    /**
     * Provides system clock for production use.
     * 
     * WHY expose Clock as a bean?
     * - Services can inject it for testability
     * - Tests can provide fixed clock
     * - Consistent time across all services
     * 
     * In tests, you can override with:
     *   Clock.fixed(Instant.parse("2026-01-15T10:00:00Z"), ZoneOffset.UTC)
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}