package com.example.machine_events;

import com.example.machine_events.dto.BatchEventRequest;
import com.example.machine_events.dto.BatchEventResponse;
import com.example.machine_events.dto.MachineEventRequest;
import com.example.machine_events.entity.MachineEvent;
import com.example.machine_events.repository.MachineEventRepository;
import com.example.machine_events.service.EventIngestionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Thread-safety tests for the event ingestion system.
 * 
 * WHAT WE'RE TESTING:
 * 1. Multiple threads submitting events simultaneously
 * 2. No data loss under concurrent load
 * 3. Proper deduplication with concurrent duplicate submissions
 * 4. Database integrity maintained
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ConcurrencyTest {
    
    private static final Logger log = LoggerFactory.getLogger(ConcurrencyTest.class);
    
    @Autowired
    private EventIngestionService ingestionService;
    
    @Autowired
    private MachineEventRepository repository;
    
    private Instant baseTime;
    
    @BeforeEach
    void setUp() {
        repository.deleteAll();
        baseTime = Instant.now();
    }
    
    // ==========================================
    // CONCURRENT UNIQUE EVENTS TEST
    // ==========================================
    
    @Test
    @DisplayName("5 concurrent threads submitting unique events - no data loss")
    void concurrentUniqueEvents_5Threads_noDataLoss() throws Exception {
        int threadCount = 5;
        int eventsPerThread = 100;
        
        runConcurrentUniqueEventsTest(threadCount, eventsPerThread);
    }
    
    @Test
    @DisplayName("10 concurrent threads submitting unique events - no data loss")
    void concurrentUniqueEvents_10Threads_noDataLoss() throws Exception {
        int threadCount = 10;
        int eventsPerThread = 50;
        
        runConcurrentUniqueEventsTest(threadCount, eventsPerThread);
    }
    
    @Test
    @DisplayName("20 concurrent threads submitting unique events - no data loss")
    void concurrentUniqueEvents_20Threads_noDataLoss() throws Exception {
        int threadCount = 20;
        int eventsPerThread = 25;
        
        runConcurrentUniqueEventsTest(threadCount, eventsPerThread);
    }
    
    private void runConcurrentUniqueEventsTest(int threadCount, int eventsPerThread) 
            throws Exception {
        
        log.info("Starting concurrent test: {} threads, {} events each", 
                threadCount, eventsPerThread);
        
        int totalEvents = threadCount * eventsPerThread;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        
        AtomicInteger totalAccepted = new AtomicInteger(0);
        AtomicInteger totalRejected = new AtomicInteger(0);
        List<Future<BatchEventResponse>> futures = new ArrayList<>();
        
        for (int t = 0; t < threadCount; t++) {
            final int threadId = t;
            
            Future<BatchEventResponse> future = executor.submit(() -> {
                try {
                    startLatch.await();
                    
                    List<MachineEventRequest> events = new ArrayList<>();
                    for (int e = 0; e < eventsPerThread; e++) {
                        String eventId = String.format("T%d-E%d", threadId, e);
                        events.add(createValidRequest(eventId));
                    }
                    
                    BatchEventRequest request = new BatchEventRequest(events);
                    BatchEventResponse response = ingestionService.processBatch(request);
                    
                    totalAccepted.addAndGet(response.getAccepted());
                    totalRejected.addAndGet(response.getRejected());
                    
                    return response;
                } finally {
                    doneLatch.countDown();
                }
            });
            
            futures.add(future);
        }
        
        long startTime = System.currentTimeMillis();
        startLatch.countDown();
        
        boolean completed = doneLatch.await(30, TimeUnit.SECONDS);
        long duration = System.currentTimeMillis() - startTime;
        
        executor.shutdown();
        
        for (Future<BatchEventResponse> future : futures) {
            future.get();
        }
        
        assertThat(completed).isTrue()
                .withFailMessage("Test timed out after 30 seconds");
        
        log.info("Concurrent test completed in {}ms: accepted={}, rejected={}",
                duration, totalAccepted.get(), totalRejected.get());
        
        assertThat(totalAccepted.get()).isEqualTo(totalEvents);
        assertThat(totalRejected.get()).isEqualTo(0);
        
        long dbCount = repository.count();
        assertThat(dbCount).isEqualTo(totalEvents)
                .withFailMessage("Expected %d events in DB, found %d", totalEvents, dbCount);
        
        log.info("All {} events stored correctly", totalEvents);
    }
    
    // ==========================================
    // CONCURRENT DUPLICATE EVENTS TEST
    // ==========================================
    
    @Test
    @DisplayName("10 threads submitting same events - proper deduplication")
    void concurrentDuplicateEvents_properDeduplication() throws Exception {
        int threadCount = 10;
        int uniqueEvents = 50;
        
        log.info("Starting duplicate test: {} threads, {} unique events submitted by each",
                threadCount, uniqueEvents);
        
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        
        AtomicInteger totalAccepted = new AtomicInteger(0);
        AtomicInteger totalDeduped = new AtomicInteger(0);
        List<Future<BatchEventResponse>> futures = new ArrayList<>();
        
        // All threads submit the SAME events
        List<MachineEventRequest> sharedEvents = new ArrayList<>();
        for (int e = 0; e < uniqueEvents; e++) {
            sharedEvents.add(createValidRequest("SHARED-E" + e));
        }
        
        for (int t = 0; t < threadCount; t++) {
            Future<BatchEventResponse> future = executor.submit(() -> {
                try {
                    startLatch.await();
                    
                    // Each thread submits its own copy of the shared events
                    List<MachineEventRequest> eventsCopy = new ArrayList<>();
                    for (MachineEventRequest orig : sharedEvents) {
                        eventsCopy.add(createValidRequest(orig.getEventId()));
                    }
                    
                    BatchEventRequest request = new BatchEventRequest(eventsCopy);
                    BatchEventResponse response = ingestionService.processBatch(request);
                    
                    totalAccepted.addAndGet(response.getAccepted());
                    totalDeduped.addAndGet(response.getDeduped());
                    
                    return response;
                } finally {
                    doneLatch.countDown();
                }
            });
            
            futures.add(future);
        }
        
        long startTime = System.currentTimeMillis();
        startLatch.countDown();
        
        boolean completed = doneLatch.await(30, TimeUnit.SECONDS);
        long duration = System.currentTimeMillis() - startTime;
        
        executor.shutdown();
        
        // Verify no exceptions thrown
        for (Future<BatchEventResponse> future : futures) {
            future.get(); // This will throw if any thread failed
        }
        
        assertThat(completed).isTrue();
        
        log.info("Duplicate test completed in {}ms: accepted={}, deduped={}",
                duration, totalAccepted.get(), totalDeduped.get());
        
        // Total processed should equal total submitted
        int totalSubmitted = threadCount * uniqueEvents;
        assertThat(totalAccepted.get() + totalDeduped.get()).isEqualTo(totalSubmitted);
        
        // Database should have exactly uniqueEvents records
        long dbCount = repository.count();
        assertThat(dbCount).isEqualTo(uniqueEvents)
                .withFailMessage("Expected %d unique events in DB, found %d", uniqueEvents, dbCount);
        
        log.info("Deduplication successful: {} unique events stored from {} submissions", 
                dbCount, totalSubmitted);
    }
    
    // ==========================================
    // CONCURRENT UPDATE TEST
    // ==========================================
    
    @Test
    @DisplayName("Concurrent updates to same event - last write wins")
    void concurrentUpdates_lastWriteWins() throws Exception {
        int threadCount = 10;
        String sharedEventId = "CONTESTED-EVENT";
        
        log.info("Starting update contention test: {} threads updating same event", threadCount);
        
        // First, insert the initial event
        MachineEventRequest initial = createValidRequest(sharedEventId);
        initial.setDefectCount(0);
        ingestionService.processBatch(new BatchEventRequest(List.of(initial)));
        
        // Small delay to ensure initial event has older receivedTime
        Thread.sleep(10);
        
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        
        AtomicInteger totalUpdated = new AtomicInteger(0);
        
        for (int t = 0; t < threadCount; t++) {
            final int threadId = t;
            
            executor.submit(() -> {
                try {
                    startLatch.await();
                    
                    MachineEventRequest update = createValidRequest(sharedEventId);
                    update.setDefectCount(threadId + 100);
                    
                    BatchEventResponse response = ingestionService.processBatch(
                            new BatchEventRequest(List.of(update)));
                    
                    totalUpdated.addAndGet(response.getUpdated());
                    
                } catch (Exception e) {
                    log.error("Thread {} failed", threadId, e);
                } finally {
                    doneLatch.countDown();
                }
            });
        }
        
        startLatch.countDown();
        
        boolean completed = doneLatch.await(30, TimeUnit.SECONDS);
        executor.shutdown();
        
        assertThat(completed).isTrue();
        
        assertThat(repository.count()).isEqualTo(1);
        
        MachineEvent finalEvent = repository.findByEventId(sharedEventId).orElseThrow();
        log.info("Final defect count after contention: {}", finalEvent.getDefectCount());
        
        assertThat(finalEvent.getDefectCount()).isBetween(100, 100 + threadCount - 1);
        
        log.info("Update contention test passed: final value = {}", finalEvent.getDefectCount());
    }
    
    // ==========================================
    // STRESS TEST
    // ==========================================
    
    @Test
    @DisplayName("Stress test: 20 threads, mixed operations")
    void stressTest_mixedOperations() throws Exception {
        int threadCount = 20;
        int operationsPerThread = 10;
        int eventsPerOperation = 20;
        
        log.info("Starting stress test: {} threads, {} ops each, {} events per op",
                threadCount, operationsPerThread, eventsPerOperation);
        
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        
        AtomicInteger successfulOperations = new AtomicInteger(0);
        AtomicInteger failedOperations = new AtomicInteger(0);
        
        for (int t = 0; t < threadCount; t++) {
            final int threadId = t;
            
            executor.submit(() -> {
                try {
                    startLatch.await();
                    
                    for (int op = 0; op < operationsPerThread; op++) {
                        try {
                            List<MachineEventRequest> events = new ArrayList<>();
                            for (int e = 0; e < eventsPerOperation; e++) {
                                String eventId = String.format("STRESS-T%d-O%d-E%d", 
                                        threadId, op, e);
                                events.add(createValidRequest(eventId));
                            }
                            
                            ingestionService.processBatch(new BatchEventRequest(events));
                            successfulOperations.incrementAndGet();
                            
                        } catch (Exception e) {
                            failedOperations.incrementAndGet();
                            log.warn("Operation failed in thread {}", threadId, e);
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }
        
        long startTime = System.currentTimeMillis();
        startLatch.countDown();
        
        boolean completed = doneLatch.await(60, TimeUnit.SECONDS);
        long duration = System.currentTimeMillis() - startTime;
        
        executor.shutdown();
        
        assertThat(completed).isTrue()
                .withFailMessage("Stress test timed out");
        
        int totalOps = threadCount * operationsPerThread;
        int totalEvents = totalOps * eventsPerOperation;
        
        log.info("Stress test completed in {}ms", duration);
        log.info("Operations: {} successful, {} failed out of {}",
                successfulOperations.get(), failedOperations.get(), totalOps);
        log.info("Events in database: {}", repository.count());
        
        assertThat(failedOperations.get()).isEqualTo(0);
        assertThat(successfulOperations.get()).isEqualTo(totalOps);
        assertThat(repository.count()).isEqualTo(totalEvents);
    }
    
    // ==========================================
    // REPEATED TEST FOR RACE CONDITIONS
    // ==========================================
    
    @RepeatedTest(5)
    @DisplayName("Repeated: concurrent inserts don't cause duplicates")
    void repeatedConcurrencyTest_noDuplicates() throws Exception {
        int threadCount = 5;
        int eventsPerThread = 20;
        
        runConcurrentUniqueEventsTest(threadCount, eventsPerThread);
    }
    
    // ==========================================
    // HELPER METHODS
    // ==========================================
    
    private MachineEventRequest createValidRequest(String eventId) {
        return new MachineEventRequest(
                eventId,
                baseTime.minus(Duration.ofMinutes(5)),
                "M-001",
                "Line-A",
                "F01",
                5000L,
                3
        );
    }
}