package com.example.machine_events.service;

import com.example.machine_events.dto.MachineStatsResponse;
import com.example.machine_events.dto.TopDefectLineResponse;
import com.example.machine_events.repository.MachineEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Service for calculating machine statistics and analytics.
 * 
 * RESPONSIBILITIES:
 * 1. Calculate machine stats (events, defects, rate, status)
 * 2. Calculate top defect lines for a factory
 * 
 * BUSINESS RULES:
 * - defectsCount excludes events with defectCount = -1
 * - avgDefectRate = defectsCount / windowHours
 * - status = "Healthy" if rate < 2.0, "Warning" otherwise
 * - Time window: start inclusive, end exclusive [start, end)
 * 
 * DESIGN DECISIONS:
 * 
 * 1. WHY @Transactional(readOnly = true)?
 *    - Hints to database that no writes will occur
 *    - Can enable optimizations (e.g., no write locks)
 *    - Documents intent clearly
 * 
 * 2. WHY calculate in database vs Java?
 *    - Database aggregation is much faster for large datasets
 *    - Reduces data transfer (only send aggregates, not all rows)
 *    - Leverages database indexes effectively
 */
@Service
public class StatsService {
    
    private static final Logger log = LoggerFactory.getLogger(StatsService.class);
    
    /**
     * Threshold for healthy status.
     * Defect rate below this = Healthy, at or above = Warning
     */
    public static final double HEALTHY_THRESHOLD = 2.0;
    
    /**
     * Status string for healthy machines.
     */
    public static final String STATUS_HEALTHY = "Healthy";
    
    /**
     * Status string for machines needing attention.
     */
    public static final String STATUS_WARNING = "Warning";
    
    private final MachineEventRepository repository;
    
    public StatsService(MachineEventRepository repository) {
        this.repository = repository;
    }
    
    /**
     * Calculates statistics for a machine within a time window.
     * 
     * ALGORITHM:
     * 1. Count events in window
     * 2. Sum defects in window (excluding -1)
     * 3. Calculate window duration in hours
     * 4. Calculate defect rate = defects / hours
     * 5. Determine status based on rate threshold
     * 
     * EDGE CASES:
     * - Zero events: returns stats with 0 counts, rate 0, status Healthy
     * - Zero window hours: rate is 0 (avoid division by zero)
     * 
     * @param machineId the machine to query
     * @param start inclusive start of time window
     * @param end exclusive end of time window
     * @return statistics for the machine in the window
     */
    @Transactional(readOnly = true)
    public MachineStatsResponse getMachineStats(String machineId, Instant start, Instant end) {
        log.debug("Calculating stats for machine {} from {} to {}", machineId, start, end);
        
        // Validate parameters
        validateTimeWindow(start, end);
        
        // Query database for aggregates
        long eventsCount = repository.countByMachineIdAndTimeWindow(machineId, start, end);
        long defectsCount = repository.sumDefectsByMachineIdAndTimeWindow(machineId, start, end);
        
        // Calculate window duration in hours
        double windowHours = calculateWindowHours(start, end);
        
        // Calculate defect rate (defects per hour)
        double avgDefectRate = calculateDefectRate(defectsCount, windowHours);
        
        // Determine health status
        String status = determineStatus(avgDefectRate);
        
        log.debug("Stats for {}: events={}, defects={}, rate={}, status={}",
                machineId, eventsCount, defectsCount, avgDefectRate, status);
        
        return new MachineStatsResponse(
                machineId,
                eventsCount,
                defectsCount,
                avgDefectRate,
                status
        );
    }
    
    /**
     * Gets top defect lines for a factory within a time window.
     * 
     * Lines are ranked by total defects (descending).
     * Each result includes:
     * - lineId
     * - totalDefects (excluding -1 values)
     * - eventCount (all events, including -1)
     * - defectsPercent (defects per 100 events, rounded to 2 decimals)
     * 
     * @param factoryId the factory to query
     * @param start inclusive start of time window
     * @param end exclusive end of time window
     * @param limit maximum number of results
     * @return list of top defect lines, ordered by defects descending
     */
    @Transactional(readOnly = true)
    public List<TopDefectLineResponse> getTopDefectLines(
            String factoryId, Instant start, Instant end, int limit) {
        
        log.debug("Getting top {} defect lines for factory {} from {} to {}",
                limit, factoryId, start, end);
        
        // Validate parameters
        validateTimeWindow(start, end);
        validateLimit(limit);
        
        // Query database for aggregated line stats
        List<MachineEventRepository.LineDefectProjection> projections =
                repository.findTopDefectLines(factoryId, start, end, limit);
        
        // Convert projections to response DTOs
        List<TopDefectLineResponse> results = projections.stream()
                .map(this::convertToResponse)
                .collect(Collectors.toList());
        
        log.debug("Found {} lines for factory {}", results.size(), factoryId);
        
        return results;
    }
    
    // ==========================================
    // PRIVATE HELPER METHODS
    // ==========================================
    
    /**
     * Validates that start is before end.
     * 
     * WHY validate here instead of controller?
     * - Defense in depth
     * - Service can be called from multiple places
     * - Catches programming errors early
     */
    private void validateTimeWindow(Instant start, Instant end) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("Start and end times are required");
        }
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException(
                    "Start time must be before end time. Got start=" + start + ", end=" + end);
        }
    }
    
    /**
     * Validates that limit is positive.
     */
    private void validateLimit(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("Limit must be positive, got: " + limit);
        }
    }
    
    /**
     * Calculates the window duration in hours.
     * 
     * WHY hours (not minutes or seconds)?
     * - Requirement specifies "defects per hour" rate
     * - More intuitive for operators to understand
     * - Standard industry metric
     * 
     * @return window duration in hours (can be fractional)
     */
    private double calculateWindowHours(Instant start, Instant end) {
        Duration duration = Duration.between(start, end);
        // Convert to hours with fractional precision
        return duration.toMillis() / (1000.0 * 60 * 60);
    }
    
    /**
     * Calculates defect rate (defects per hour).
     * 
     * EDGE CASE: If window is 0 hours (shouldn't happen with validation),
     * return 0 to avoid division by zero.
     * 
     * @param defectsCount total defects in window
     * @param windowHours duration of window in hours
     * @return defects per hour
     */
    private double calculateDefectRate(long defectsCount, double windowHours) {
        if (windowHours <= 0) {
            log.warn("Window hours is {} - returning rate of 0", windowHours);
            return 0.0;
        }
        return defectsCount / windowHours;
    }
    
    /**
     * Determines health status based on defect rate.
     * 
     * BUSINESS RULE:
     * - rate < 2.0 → Healthy
     * - rate >= 2.0 → Warning
     * 
     * WHY 2.0?
     * - Defined in requirements
     * - Represents acceptable defect threshold
     * - Could be made configurable if needed
     */
    private String determineStatus(double defectRate) {
        return defectRate < HEALTHY_THRESHOLD ? STATUS_HEALTHY : STATUS_WARNING;
    }
    
    /**
     * Converts a database projection to response DTO.
     * 
     * WHY separate method?
     * - Single Responsibility: conversion logic in one place
     * - Easier to test if extracted
     * - Clean stream mapping
     */
    private TopDefectLineResponse convertToResponse(
            MachineEventRepository.LineDefectProjection projection) {
        return new TopDefectLineResponse(
                projection.getLineId(),
                projection.getTotalDefects(),
                projection.getEventCount()
        );
    }
}