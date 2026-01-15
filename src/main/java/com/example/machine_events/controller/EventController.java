package com.example.machine_events.controller;

import com.example.machine_events.dto.BatchEventRequest;
import com.example.machine_events.dto.BatchEventResponse;
import com.example.machine_events.service.EventIngestionService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST Controller for event ingestion.
 * 
 * ENDPOINTS:
 * - POST /events/batch - ingest batch of machine events
 * 
 * DESIGN DECISIONS:
 * 
 * 1. WHY POST for batch ingestion?
 *    - POST is for creating resources
 *    - Request body contains data (not idempotent due to receivedTime)
 *    - Large payloads don't fit in URL
 * 
 * 2. WHY return 200 OK (not 201 Created)?
 *    - Batch may have mix of accepted/rejected/deduped
 *    - Response body indicates what happened
 *    - 201 implies single resource created
 * 
 * 3. WHY @Valid on request body?
 *    - Triggers bean validation before method executes
 *    - Fails fast with clear error messages
 *    - Reduces boilerplate validation code
 */
@RestController
@RequestMapping("/events")
public class EventController {
    
    private static final Logger log = LoggerFactory.getLogger(EventController.class);
    
    private final EventIngestionService ingestionService;
    
    public EventController(EventIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }
    
    /**
     * Ingests a batch of machine events.
     * 
     * ENDPOINT: POST /events/batch
     * 
     * REQUEST BODY:
     * {
     *   "events": [
     *     {
     *       "eventId": "E-123",
     *       "eventTime": "2026-01-15T10:12:03.123Z",
     *       "machineId": "M-001",
     *       "lineId": "Line-A",
     *       "factoryId": "F01",
     *       "durationMs": 4312,
     *       "defectCount": 0
     *     },
     *     ...
     *   ]
     * }
     * 
     * RESPONSE:
     * {
     *   "accepted": 10,
     *   "deduped": 2,
     *   "updated": 1,
     *   "rejected": 3,
     *   "rejectionDetails": [
     *     {"eventId": "E-456", "reason": "durationMs must be >= 0"}
     *   ]
     * }
     * 
     * @param request batch of events to process
     * @return summary of processing results
     */
    @PostMapping("/batch")
    public ResponseEntity<BatchEventResponse> ingestBatch(
            @Valid @RequestBody BatchEventRequest request) {
        
        log.info("Received batch request with {} events", 
                request.getEvents() != null ? request.getEvents().size() : 0);
        
        long startTime = System.currentTimeMillis();
        
        BatchEventResponse response = ingestionService.processBatch(request);
        
        long duration = System.currentTimeMillis() - startTime;
        log.info("Batch processed in {}ms: accepted={}, deduped={}, updated={}, rejected={}",
                duration, response.getAccepted(), response.getDeduped(),
                response.getUpdated(), response.getRejected());
        
        return ResponseEntity.ok(response);
    }
}