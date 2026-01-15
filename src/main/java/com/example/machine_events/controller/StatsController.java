package com.example.machine_events.controller;

import com.example.machine_events.dto.MachineStatsResponse;
import com.example.machine_events.dto.TopDefectLineResponse;
import com.example.machine_events.service.StatsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * REST Controller for statistics endpoints.
 * 
 * ENDPOINTS:
 * - GET /stats - machine statistics for a time window
 * - GET /stats/top-defect-lines - top defect lines for a factory
 * 
 * DESIGN DECISIONS:
 * 
 * 1. WHY GET for stats?
 *    - Read-only operations
 *    - Cacheable responses
 *    - Parameters fit in URL
 * 
 * 2. WHY @RequestParam for filters?
 *    - Standard REST convention for query parameters
 *    - Easy to add optional parameters later
 *    - Clear API documentation
 * 
 * 3. WHY ISO_DATE_TIME format?
 *    - Industry standard (ISO 8601)
 *    - Timezone-aware
 *    - Works with Instant directly
 */
@RestController
@RequestMapping("/stats")
public class StatsController {
    
    private static final Logger log = LoggerFactory.getLogger(StatsController.class);
    
    /**
     * Default limit for top defect lines if not specified.
     */
    private static final int DEFAULT_LIMIT = 10;
    
    /**
     * Maximum allowed limit to prevent performance issues.
     */
    private static final int MAX_LIMIT = 100;
    
    private final StatsService statsService;
    
    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }
    
    /**
     * Gets statistics for a machine within a time window.
     * 
     * ENDPOINT: GET /stats?machineId=M-001&start=2026-01-15T00:00:00Z&end=2026-01-16T00:00:00Z
     * 
     * PARAMETERS:
     * - machineId (required): machine identifier
     * - start (required): inclusive start of time window (ISO 8601)
     * - end (required): exclusive end of time window (ISO 8601)
     * 
     * RESPONSE:
     * {
     *   "machineId": "M-001",
     *   "eventsCount": 150,
     *   "defectsCount": 12,
     *   "avgDefectRate": 0.5,
     *   "status": "Healthy"
     * }
     * 
     * TIME WINDOW: [start, end) - start inclusive, end exclusive
     * 
     * @param machineId machine to query
     * @param start inclusive start time
     * @param end exclusive end time
     * @return statistics for the machine
     */
    @GetMapping
    public ResponseEntity<MachineStatsResponse> getMachineStats(
            @RequestParam String machineId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end) {
        
        log.debug("Getting stats for machine {} from {} to {}", machineId, start, end);
        
        MachineStatsResponse response = statsService.getMachineStats(machineId, start, end);
        
        log.debug("Stats for {}: events={}, defects={}, rate={}, status={}",
                machineId, response.getEventsCount(), response.getDefectsCount(),
                response.getAvgDefectRate(), response.getStatus());
        
        return ResponseEntity.ok(response);
    }
    
    /**
     * Gets top defect lines for a factory within a time window.
     * 
     * ENDPOINT: GET /stats/top-defect-lines?factoryId=F01&from=2026-01-15T00:00:00Z&to=2026-01-16T00:00:00Z&limit=10
     * 
     * PARAMETERS:
     * - factoryId (required): factory identifier
     * - from (required): inclusive start of time window (ISO 8601)
     * - to (required): exclusive end of time window (ISO 8601)
     * - limit (optional): max results to return (default: 10, max: 100)
     * 
     * RESPONSE:
     * [
     *   {
     *     "lineId": "Line-A",
     *     "totalDefects": 150,
     *     "eventCount": 1000,
     *     "defectsPercent": 15.00
     *   },
     *   ...
     * ]
     * 
     * Results are ordered by totalDefects descending.
     * 
     * @param factoryId factory to query
     * @param from inclusive start time
     * @param to exclusive end time
     * @param limit maximum number of results (default 10)
     * @return list of top defect lines
     */
    @GetMapping("/top-defect-lines")
    public ResponseEntity<List<TopDefectLineResponse>> getTopDefectLines(
            @RequestParam String factoryId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "10") int limit) {
        
        log.debug("Getting top {} defect lines for factory {} from {} to {}",
                limit, factoryId, from, to);
        
        // Validate and cap the limit
        int effectiveLimit = validateAndCapLimit(limit);
        
        List<TopDefectLineResponse> response = statsService.getTopDefectLines(
                factoryId, from, to, effectiveLimit);
        
        log.debug("Found {} lines for factory {}", response.size(), factoryId);
        
        return ResponseEntity.ok(response);
    }
    
    /**
     * Validates and caps the limit parameter.
     * 
     * WHY cap the limit?
     * - Prevents clients from requesting huge result sets
     * - Protects database and network resources
     * - Ensures predictable performance
     * 
     * @param limit requested limit
     * @return validated limit (between 1 and MAX_LIMIT)
     */
    private int validateAndCapLimit(int limit) {
        if (limit <= 0) {
            log.warn("Invalid limit {} requested, using default {}", limit, DEFAULT_LIMIT);
            return DEFAULT_LIMIT;
        }
        if (limit > MAX_LIMIT) {
            log.warn("Limit {} exceeds maximum, capping to {}", limit, MAX_LIMIT);
            return MAX_LIMIT;
        }
        return limit;
    }
}