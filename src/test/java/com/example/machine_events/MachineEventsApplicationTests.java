package com.example.machine_events;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Smoke test to verify application context loads successfully.
 * 
 * WHY this simple test?
 * - Catches configuration errors early
 * - Verifies all beans can be created
 * - Fails fast if dependencies are misconfigured
 */
@SpringBootTest
class MachineEventsApplicationTests {
    
    @Test
    void contextLoads() {
        // If this test passes, the application context started successfully.
        // No assertions needed - the test fails if context creation throws.
    }
}