package com.example.machine_events;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Main entry point for the Machine Events application.
 * 
 * WHY @SpringBootApplication?
 * - Combines three annotations:
 *   1. @Configuration - marks class as bean definition source
 *   2. @EnableAutoConfiguration - enables Spring Boot auto-config
 *   3. @ComponentScan - scans this package and sub-packages for beans
 * 
 * This single annotation bootstraps the entire application.
 */
@SpringBootApplication
public class MachineEventsApplication {
    
    public static void main(String[] args) {
        // SpringApplication.run() does all the heavy lifting:
        // 1. Creates ApplicationContext
        // 2. Registers beans
        // 3. Starts embedded Tomcat
        // 4. Initializes database connection
        SpringApplication.run(MachineEventsApplication.class, args);
    }
}