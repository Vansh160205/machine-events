package com.example.machine_events.service;

import com.example.machine_events.dto.BatchEventRequest;
import com.example.machine_events.dto.BatchEventResponse;
import com.example.machine_events.dto.MachineEventRequest;
import com.example.machine_events.entity.MachineEvent;
import com.example.machine_events.repository.MachineEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Service for ingesting machine events with deduplication and update logic.
 * 
 * CORE RESPONSIBILITIES:
 * 1. Validate incoming events
 * 2. Deduplicate identical events (same eventId + same payload)
 * 3. Update events when payload changes (newer receivedTime wins)
 * 4. Reject invalid events with clear reasons
 * 
 * THREAD SAFETY:
 * - Uses EventPersistenceHelper for isolated transaction boundaries
 * - Each save attempt is in its own transaction
 * - Concurrent conflicts are handled gracefully
 * 
 * NOTE: This service is NOT @Transactional itself.
 * Transaction management is delegated to EventPersistenceHelper.
 * This allows proper handling of concurrent insert conflicts.
 */
@Service
public class EventIngestionService {
    
    private static final Logger log = LoggerFactory.getLogger(EventIngestionService.class);
    
    private final MachineEventRepository repository;
    private final EventValidationService validationService;
    private final EventPersistenceHelper persistenceHelper;
    private final Clock clock;
    
    public EventIngestionService(MachineEventRepository repository,
                                  EventValidationService validationService,
                                  EventPersistenceHelper persistenceHelper,
                                  Clock clock) {
        this.repository = repository;
        this.validationService = validationService;
        this.persistenceHelper = persistenceHelper;
        this.clock = clock;
    }
    
    /**
     * Processes a batch of machine events.
     * 
     * NOTE: This method is NOT @Transactional.
     * 
     * WHY no @Transactional here?
     * - Allows fine-grained transaction control via helper service
     * - Enables graceful handling of concurrent conflicts
     * - Prevents session corruption when conflicts occur
     * 
     * @param request the batch of events to process
     * @return response with counts and rejection details
     */
    public BatchEventResponse processBatch(BatchEventRequest request) {
        log.info("Processing batch of {} events", request.getEvents().size());
        
        BatchEventResponse response = new BatchEventResponse();
        Instant receivedTime = Instant.now(clock);
        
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
        Map<String, MachineEventRequest> uniqueRequests = deduplicateWithinBatch(validRequests);
        
        // Step 3: Extract eventIds and batch-fetch existing events
        Set<String> eventIds = uniqueRequests.keySet();
        Map<String, MachineEvent> existingEvents = fetchExistingEventsAsMap(eventIds);
        
        log.debug("Found {} existing events out of {} in batch", 
                existingEvents.size(), uniqueRequests.size());
        
        // Step 4: Process each event - determine action (insert/update/dedupe)
        List<MachineEvent> newEvents = new ArrayList<>();
        List<MachineEvent> updatedEvents = new ArrayList<>();
        int dedupedCount = 0;
        
        for (MachineEventRequest eventRequest : uniqueRequests.values()) {
            MachineEvent existingEvent = existingEvents.get(eventRequest.getEventId());
            
            if (existingEvent == null) {
                // New event - add to insert list
                MachineEvent newEvent = convertToEntity(eventRequest, receivedTime);
                newEvents.add(newEvent);
                log.debug("Event {} marked for insert (new)", eventRequest.getEventId());
                
            } else {
                // Event exists - check for dedupe or update
                MachineEvent incomingEvent = convertToEntity(eventRequest, receivedTime);
                
                if (existingEvent.hasSamePayload(incomingEvent)) {
                    dedupedCount++;
                    log.debug("Event {} deduplicated (identical payload)", eventRequest.getEventId());
                    
                } else {
                    if (receivedTime.isAfter(existingEvent.getReceivedTime())) {
                        existingEvent.updateFrom(incomingEvent);
                        updatedEvents.add(existingEvent);
                        log.debug("Event {} marked for update (newer receivedTime)", eventRequest.getEventId());
                    } else {
                        dedupedCount++;
                        log.debug("Event {} ignored (older receivedTime)", eventRequest.getEventId());
                    }
                }
            }
        }
        
        // Step 5: Save new events with conflict handling
        int actuallyAccepted = persistenceHelper.saveEventsWithConflictHandling(newEvents);
        int conflictDeduped = newEvents.size() - actuallyAccepted;
        
        // Step 6: Save updated events
        persistenceHelper.saveUpdatedEvents(updatedEvents);
        
        // Update response with accurate counts
        response.setAccepted(actuallyAccepted);
        response.setDeduped(dedupedCount + conflictDeduped);
        response.setUpdated(updatedEvents.size());
        
        log.info("Batch processed: accepted={}, deduped={}, updated={}, rejected={}",
                response.getAccepted(), response.getDeduped(), 
                response.getUpdated(), response.getRejected());
        
        return response;
    }
    
    /**
     * Deduplicates events within the same batch.
     */
    private Map<String, MachineEventRequest> deduplicateWithinBatch(
            List<MachineEventRequest> requests) {
        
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
     */
    private MachineEvent convertToEntity(MachineEventRequest request, Instant receivedTime) {
        return new MachineEvent(
                request.getEventId(),
                request.getEventTime(),
                receivedTime,
                request.getMachineId(),
                request.getLineId(),
                request.getFactoryId(),
                request.getDurationMs(),
                request.getDefectCount()
        );
    }
    
    /**
     * Processes a single event.
     */
    public BatchEventResponse processSingleEvent(MachineEventRequest request) {
        BatchEventRequest batchRequest = new BatchEventRequest(List.of(request));
        return processBatch(batchRequest);
    }
}