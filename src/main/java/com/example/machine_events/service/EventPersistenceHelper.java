package com.example.machine_events.service;

import com.example.machine_events.entity.MachineEvent;
import com.example.machine_events.repository.MachineEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Helper service for event persistence with proper transaction boundaries.
 * 
 * WHY a separate service?
 * - Spring AOP only works on external method calls
 * - REQUIRES_NEW must be called from a different bean
 * - Isolates transaction failures from the main flow
 * 
 * WHY REQUIRES_NEW?
 * - Creates a new transaction for each save attempt
 * - If one save fails, it doesn't corrupt other operations
 * - Allows graceful handling of concurrent insert conflicts
 */
@Service
public class EventPersistenceHelper {
    
    private static final Logger log = LoggerFactory.getLogger(EventPersistenceHelper.class);
    
    private final MachineEventRepository repository;
    
    public EventPersistenceHelper(MachineEventRepository repository) {
        this.repository = repository;
    }
    
    /**
     * Saves a batch of events, handling conflicts gracefully.
     * 
     * First attempts a batch save (fast path).
     * If that fails due to conflicts, falls back to individual saves.
     * 
     * @param events events to save
     * @return number of events successfully saved
     */
    public int saveEventsWithConflictHandling(List<MachineEvent> events) {
        if (events.isEmpty()) {
            return 0;
        }
        
        // Try batch save first (optimistic path)
        try {
            return saveBatch(events);
        } catch (DataIntegrityViolationException e) {
            log.debug("Batch save failed due to conflict, falling back to individual saves");
            return saveIndividually(events);
        }
    }
    
    /**
     * Attempts to save all events in a single transaction.
     * 
     * WHY separate method with @Transactional?
     * - Isolates the batch operation in its own transaction
     * - If it fails, the calling code can handle it cleanly
     * 
     * @param events events to save
     * @return number of events saved
     * @throws DataIntegrityViolationException if any event conflicts
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int saveBatch(List<MachineEvent> events) {
        repository.saveAll(events);
        log.debug("Batch saved {} events successfully", events.size());
        return events.size();
    }
    
    /**
     * Saves events individually, each in its own transaction.
     * 
     * @param events events to save
     * @return number of events successfully saved
     */
    public int saveIndividually(List<MachineEvent> events) {
        int successCount = 0;
        
        for (MachineEvent event : events) {
            if (trySaveEvent(event)) {
                successCount++;
            }
        }
        
        log.debug("Individual saves: {} succeeded out of {}", successCount, events.size());
        return successCount;
    }
    
    /**
     * Attempts to save a single event in its own transaction.
     * 
     * WHY REQUIRES_NEW?
     * - Each save attempt is isolated
     * - If one fails, others can still succeed
     * - Prevents session corruption from affecting other operations
     * 
     * @param event the event to save
     * @return true if saved successfully, false if already exists or conflict
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean trySaveEvent(MachineEvent event) {
        try {
            // Check if already exists (another thread may have inserted)
            if (repository.existsByEventId(event.getEventId())) {
                log.debug("Event {} already exists (concurrent insert)", event.getEventId());
                return false;
            }
            
            repository.save(event);
            log.debug("Event {} saved successfully", event.getEventId());
            return true;
            
        } catch (DataIntegrityViolationException e) {
            // Race condition: another thread inserted between our check and save
            log.debug("Event {} conflict during save (concurrent insert)", event.getEventId());
            return false;
        }
    }
    
    /**
     * Saves updated events (these shouldn't conflict on unique constraint).
     * 
     * @param events events to update
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveUpdatedEvents(List<MachineEvent> events) {
        if (!events.isEmpty()) {
            repository.saveAll(events);
            log.debug("Saved {} updated events", events.size());
        }
    }
}