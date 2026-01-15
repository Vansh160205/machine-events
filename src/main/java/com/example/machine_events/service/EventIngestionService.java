package com.example.machine_events.service;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.machine_events.dto.BatchEventRequest;
import com.example.machine_events.dto.BatchEventResponse;
import com.example.machine_events.dto.MachineEventRequest;
import com.example.machine_events.entity.MachineEvent;
import com.example.machine_events.repository.MachineEventRepository;


/**
 * Service for ingesting machine events with deduplication and update logic.
 * 
 * CORE RESPONSIBILITIES:
 * 1. Validate incoming events
 * 2. Deduplicate identical events (same eventId + same payload)
 * 3. Update events when payload changes (newer receivedTime wins)
 * 4. Reject invalid events with clear reasons
 * 
 * DEDUPLICATION RULES:
 * - Same eventId + identical payload → DEDUPE (no action needed)
 * - Same eventId + different payload + newer receivedTime → UPDATE
 * - Same eventId + different payload + older receivedTime → IGNORE (keep existing)
 * 
 * THREAD SAFETY:
 * - Uses @Transactional with database-level locking
 * - Unique constraint on eventId prevents duplicate inserts
 * - Batch lookup minimizes race condition window
 * 
 * PERFORMANCE STRATEGY:
 * - Single batch query to fetch existing events (not N queries)
 * - Bulk save at the end (Hibernate batches the inserts)
 * - Validation happens before any database operations
 */
@Service
public class EventIngestionService {
    
    private static final Logger log = LoggerFactory.getLogger(EventIngestionService.class);
    
    private final MachineEventRepository repository;
    private final EventValidationService validationService;
    private final Clock clock;
    
    /**
     * Constructor injection of dependencies.
     * 
     * WHY these dependencies?
     * - repository: for database operations
     * - validationService: for event validation
     * - clock: for setting receivedTime (testable)
     */
    public EventIngestionService(MachineEventRepository repository,
                                  EventValidationService validationService,
                                  Clock clock) {
        this.repository = repository;
        this.validationService = validationService;
        this.clock = clock;
    }
    
    /**
     * Processes a batch of machine events.
     * 
     * ALGORITHM:
     * 1. Validate all events, separating valid from invalid
     * 2. Extract eventIds from valid events
     * 3. Batch-fetch existing events with those eventIds
     * 4. For each valid event:
     *    - If eventId not in database → INSERT (accepted)
     *    - If eventId exists + same payload → DEDUPE
     *    - If eventId exists + different payload + newer → UPDATE
     *    - If eventId exists + different payload + older → IGNORE
     * 5. Save all new/updated events
     * 6. Return detailed response
     * 
     * WHY @Transactional?
     * - Ensures atomicity: all-or-nothing for the batch
     * - Provides database-level isolation from concurrent batches
     * - Enables Hibernate batching for performance
     * 
     * @param request the batch of events to process
     * @return response with counts and rejection details
     */
    @Transactional
    public BatchEventResponse processBatch(BatchEventRequest request) {
        log.info("Processing batch of {} events", request.getEvents().size());
        
        BatchEventResponse response = new BatchEventResponse();
        Instant now = Instant.now(clock);
        Instant receivedTime=now;

        // Step 1: Validate all events and separate valid from invalid
        List<MachineEventRequest> validRequests = new ArrayList<>();
        
        for (MachineEventRequest eventRequest : request.getEvents()) {
            ValidationResult validationResult = validationService.validate(eventRequest);


        if (validationResult.isInvalid()) {
            response.addRejection(eventRequest.getEventId(), validationResult.getReason());
            log.debug("Event {} rejected: {}", eventRequest.getEventId(), validationResult.getReason());
        } else {
            validRequests.add(eventRequest);
        }

        }
        
        if (validRequests.isEmpty()) {
            log.info("All events rejected or empty batch");
            return response;
        }
        
        // Step 2: Handle deduplication within the same batch
        // If same eventId appears multiple times in batch, keep the last one
        Map<String, MachineEventRequest> uniqueRequests = deduplicateWithinBatch(validRequests);
        
        // Step 3: Extract eventIds and batch-fetch existing events
        Set<String> eventIds = uniqueRequests.keySet();
        Map<String, MachineEvent> existingEvents = fetchExistingEventsAsMap(eventIds);
        
        log.debug("Found {} existing events out of {} in batch", 
                existingEvents.size(), uniqueRequests.size());
        
        // Step 4: Process each event - determine action (insert/update/dedupe)
        List<MachineEvent> eventsToSave = new ArrayList<>();
        
        for (MachineEventRequest eventRequest : uniqueRequests.values()) {
            MachineEvent existingEvent = existingEvents.get(eventRequest.getEventId());
            
            if (existingEvent == null) {
                // New event - create and add to save list
                MachineEvent newEvent = convertToEntity(eventRequest, receivedTime);
                eventsToSave.add(newEvent);
                response.incrementAccepted();
                log.debug("Event {} accepted (new)", eventRequest.getEventId());
                
            } else {
                // Event exists - check for dedupe or update
                MachineEvent incomingEvent = convertToEntity(eventRequest, receivedTime);
                
                if (existingEvent.hasSamePayload(incomingEvent)) {
                    // Identical payload - deduplicate
                    response.incrementDeduped();
                    log.debug("Event {} deduplicated (identical payload)", eventRequest.getEventId());
                    
                } else {
                    // Different payload - check receivedTime for update
                    if (receivedTime.isAfter(existingEvent.getReceivedTime())) {
                        // Newer event - update existing
                        existingEvent.updateFrom(incomingEvent);
                        eventsToSave.add(existingEvent);
                        response.incrementUpdated();
                        log.debug("Event {} updated (newer receivedTime)", eventRequest.getEventId());
                        
                    } else {
                        // Older event - ignore (keep existing)
                        response.incrementDeduped(); // Count as deduped since we're keeping existing
                        log.debug("Event {} ignored (older receivedTime)", eventRequest.getEventId());
                    }
                }
            }
        }
        
        // Step 5: Save all new and updated events
        if (!eventsToSave.isEmpty()) {
            repository.saveAll(eventsToSave);
            log.debug("Saved {} events to database", eventsToSave.size());
        }
        
        log.info("Batch processed: accepted={}, deduped={}, updated={}, rejected={}",
                response.getAccepted(), response.getDeduped(), 
                response.getUpdated(), response.getRejected());
        
        return response;
    }
    
    /**
     * Deduplicates events within the same batch.
     * 
     * WHY is this needed?
     * - A single batch might contain duplicate eventIds
     * - We should process the last occurrence (most recent in submission order)
     * - Prevents unique constraint violations during batch insert
     * 
     * @param requests list of valid requests
     * @return map of eventId to request (last occurrence wins)
     */
    private Map<String, MachineEventRequest> deduplicateWithinBatch(
            List<MachineEventRequest> requests) {
        
        // LinkedHashMap preserves insertion order (useful for debugging)
        // Later entries overwrite earlier ones with same key
        Map<String, MachineEventRequest> result = new LinkedHashMap<>();
        
        for (MachineEventRequest request : requests) {
            result.put(request.getEventId(), request);
        }
        
        int duplicatesRemoved = requests.size() - result.size();
        if (duplicatesRemoved > 0) {
            log.debug("Removed {} intra-batch duplicates", duplicatesRemoved);
        }
        
        return result;
    }
    
    /**
     * Fetches existing events by eventIds and returns as a map.
     * 
     * WHY a map?
     * - O(1) lookup when processing each event
     * - Single database query for all lookups (not N queries)
     * 
     * @param eventIds set of eventIds to look up
     * @return map of eventId to existing MachineEvent
     */
    private Map<String, MachineEvent> fetchExistingEventsAsMap(Set<String> eventIds) {
        if (eventIds.isEmpty()) {
            return Collections.emptyMap();
        }
        
        List<MachineEvent> existingEvents = repository.findByEventIdIn(eventIds);
        
        return existingEvents.stream()
                .collect(Collectors.toMap(
                        MachineEvent::getEventId,
                        Function.identity()
                ));
    }
    
    /**
     * Converts a request DTO to an entity.
     * 
     * IMPORTANT: receivedTime is set by the backend, not from client.
     * This prevents clients from manipulating update priority.
     * 
     * @param request the incoming event request
     * @param receivedTime the time the backend received this event
     * @return a new MachineEvent entity
     */
    private MachineEvent convertToEntity(MachineEventRequest request, Instant receivedTime) {
        return new MachineEvent(
                request.getEventId(),
                request.getEventTime(),
                receivedTime,  // Set by backend, not client
                request.getMachineId(),
                request.getLineId(),
                request.getFactoryId(),
                request.getDurationMs(),
                request.getDefectCount()
        );
    }
    
    /**
     * Processes a single event.
     * Convenience method that wraps single event in a batch.
     * 
     * WHY have this method?
     * - Simpler API for single-event use cases
     * - Reuses batch logic (DRY principle)
     * - Could be optimized later if needed
     */
    public BatchEventResponse processSingleEvent(MachineEventRequest request) {
        BatchEventRequest batchRequest = new BatchEventRequest(List.of(request));
        return processBatch(batchRequest);
    }
}