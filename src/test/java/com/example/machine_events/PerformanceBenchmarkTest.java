package com.example.machine_events;

import com.example.machine_events.dto.BatchEventRequest;
import com.example.machine_events.dto.BatchEventResponse;
import com.example.machine_events.dto.MachineEventRequest;
import com.example.machine_events.repository.MachineEventRepository;
import com.example.machine_events.service.EventIngestionService;
import org.junit.jupiter.api.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Performance benchmark tests for the event ingestion system.
 * 
 * REQUIREMENT:
 * - Batch of 1000 events must complete in < 1 second
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PerformanceBenchmarkTest {
    
    private static final Logger log = LoggerFactory.getLogger(PerformanceBenchmarkTest.class);
    
    private static final long MAX_ALLOWED_MS = 1000;
    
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
    // CORE BENCHMARK: 1000 EVENTS < 1 SECOND
    // ==========================================
    
    @Test
    @Order(1)
    @DisplayName("BENCHMARK: 1000 events in < 1 second")
    void benchmark_1000Events_underOneSecond() {
        int eventCount = 1000;
        
        List<MachineEventRequest> events = createEventBatch(eventCount, "BENCH");
        BatchEventRequest request = new BatchEventRequest(events);
        
        warmUp();
        
        long startTime = System.currentTimeMillis();
        BatchEventResponse response = ingestionService.processBatch(request);
        long duration = System.currentTimeMillis() - startTime;
        
        double eventsPerSecond = (eventCount * 1000.0) / duration;
        
        log.info("========================================");
        log.info("BENCHMARK RESULTS: 1000 Events");
        log.info("========================================");
        log.info("Total time: {} ms", duration);
        log.info("Throughput: {} events/second", String.format("%.2f", eventsPerSecond));
        log.info("Accepted: {}", response.getAccepted());
        log.info("Rejected: {}", response.getRejected());
        log.info("Target: < {} ms", MAX_ALLOWED_MS);
        log.info("Result: {}", duration < MAX_ALLOWED_MS ? "PASS ✓" : "FAIL ✗");
        log.info("========================================");
        
        assertThat(response.getAccepted()).isEqualTo(eventCount);
        assertThat(response.getRejected()).isEqualTo(0);
        assertThat(repository.count()).isEqualTo(eventCount);
        
        assertThat(duration)
                .withFailMessage("Processing took %d ms, exceeds limit of %d ms", 
                        duration, MAX_ALLOWED_MS)
                .isLessThan(MAX_ALLOWED_MS);
    }
    
    // ==========================================
    // SCALABILITY BENCHMARKS
    // ==========================================
    
    @Test
    @Order(2)
    @DisplayName("BENCHMARK: 500 events")
    void benchmark_500Events() {
        runBenchmark(500, "B500");
    }
    
    @Test
    @Order(3)
    @DisplayName("BENCHMARK: 2000 events")
    void benchmark_2000Events() {
        runBenchmark(2000, "B2000");
    }
    
    @Test
    @Order(4)
    @DisplayName("BENCHMARK: 5000 events")
    void benchmark_5000Events() {
        runBenchmark(5000, "B5000");
    }
    
    // ==========================================
    // MULTIPLE BATCH BENCHMARK
    // ==========================================
    
    @Test
    @Order(5)
    @DisplayName("BENCHMARK: 10 batches of 100 events each")
    void benchmark_multipleBatches() {
        int batchCount = 10;
        int eventsPerBatch = 100;
        int totalEvents = batchCount * eventsPerBatch;
        
        warmUp();
        
        long startTime = System.currentTimeMillis();
        
        int totalAccepted = 0;
        for (int b = 0; b < batchCount; b++) {
            List<MachineEventRequest> events = createEventBatch(
                    eventsPerBatch, String.format("MULTI-B%d", b));
            BatchEventResponse response = ingestionService.processBatch(
                    new BatchEventRequest(events));
            totalAccepted += response.getAccepted();
        }
        
        long duration = System.currentTimeMillis() - startTime;
        double eventsPerSecond = (totalEvents * 1000.0) / duration;
        
        log.info("========================================");
        log.info("BENCHMARK: {} Batches x {} Events", batchCount, eventsPerBatch);
        log.info("========================================");
        log.info("Total time: {} ms", duration);
        log.info("Throughput: {} events/second", String.format("%.2f", eventsPerSecond));
        log.info("Average per batch: {} ms", duration / batchCount);
        log.info("========================================");
        
        assertThat(totalAccepted).isEqualTo(totalEvents);
        assertThat(repository.count()).isEqualTo(totalEvents);
    }
    
    // ==========================================
    // DEDUPLICATION PERFORMANCE
    // ==========================================
    
    @Test
    @Order(6)
    @DisplayName("BENCHMARK: Deduplication performance (1000 duplicates)")
    void benchmark_deduplicationPerformance() {
        int eventCount = 1000;
        
        // First, insert original events
        List<MachineEventRequest> originalEvents = createEventBatch(eventCount, "DUP");
        ingestionService.processBatch(new BatchEventRequest(originalEvents));
        
        assertThat(repository.count()).isEqualTo(eventCount);
        
        // FIX: Do NOT call warmUp() here - it deletes all data!
        // Just recreate the same batch for duplicate testing
        
        List<MachineEventRequest> duplicateEvents = createEventBatch(eventCount, "DUP");
        
        long startTime = System.currentTimeMillis();
        BatchEventResponse response = ingestionService.processBatch(
                new BatchEventRequest(duplicateEvents));
        long duration = System.currentTimeMillis() - startTime;
        
        log.info("========================================");
        log.info("BENCHMARK: Deduplication ({} duplicates)", eventCount);
        log.info("========================================");
        log.info("Total time: {} ms", duration);
        log.info("Deduped: {}", response.getDeduped());
        log.info("Accepted: {}", response.getAccepted());
        log.info("========================================");
        
        // All should be deduplicated
        assertThat(response.getDeduped()).isEqualTo(eventCount);
        assertThat(response.getAccepted()).isEqualTo(0);
        
        // Still same count in database
        assertThat(repository.count()).isEqualTo(eventCount);
        
        // Deduplication should also be fast
        assertThat(duration).isLessThan(MAX_ALLOWED_MS);
    }
    
    // ==========================================
    // STATS QUERY PERFORMANCE
    // ==========================================
    
    @Test
    @Order(7)
    @DisplayName("BENCHMARK: Stats query with 10000 events in database")
    void benchmark_statsQueryPerformance() {
        int totalEvents = 10000;
        int batchSize = 1000;
        int batches = totalEvents / batchSize;
        
        log.info("Inserting {} events for stats benchmark...", totalEvents);
        
        for (int b = 0; b < batches; b++) {
            List<MachineEventRequest> events = new ArrayList<>();
            for (int e = 0; e < batchSize; e++) {
                MachineEventRequest event = new MachineEventRequest(
                        String.format("STATS-B%d-E%d", b, e),
                        baseTime.minus(Duration.ofMinutes(b * 10 + e % 10)),
                        "M-001",
                        "Line-A",
                        "F01",
                        5000L,
                        e % 10
                );
                events.add(event);
            }
            ingestionService.processBatch(new BatchEventRequest(events));
        }
        
        assertThat(repository.count()).isEqualTo(totalEvents);
        
        Instant start = baseTime.minus(Duration.ofHours(24));
        Instant end = baseTime.plus(Duration.ofHours(1));
        
        // Warm up
        repository.countByMachineIdAndTimeWindow("M-001", start, end);
        
        // Measure count query
        long countStart = System.currentTimeMillis();
        for (int i = 0; i < 100; i++) {
            repository.countByMachineIdAndTimeWindow("M-001", start, end);
        }
        long countDuration = System.currentTimeMillis() - countStart;
        
        // Measure sum query
        long sumStart = System.currentTimeMillis();
        for (int i = 0; i < 100; i++) {
            repository.sumDefectsByMachineIdAndTimeWindow("M-001", start, end);
        }
        long sumDuration = System.currentTimeMillis() - sumStart;
        
        log.info("========================================");
        log.info("BENCHMARK: Stats Queries ({} events in DB)", totalEvents);
        log.info("========================================");
        log.info("Count query (100 iterations): {} ms ({} ms/query)", 
                countDuration, countDuration / 100.0);
        log.info("Sum query (100 iterations): {} ms ({} ms/query)", 
                sumDuration, sumDuration / 100.0);
        log.info("========================================");
        
        assertThat(countDuration / 100.0).isLessThan(10);
        assertThat(sumDuration / 100.0).isLessThan(10);
    }
    
    // ==========================================
    // HELPER METHODS
    // ==========================================
    
    private void runBenchmark(int eventCount, String prefix) {
        List<MachineEventRequest> events = createEventBatch(eventCount, prefix);
        BatchEventRequest request = new BatchEventRequest(events);
        
        warmUp();
        
        long startTime = System.currentTimeMillis();
        BatchEventResponse response = ingestionService.processBatch(request);
        long duration = System.currentTimeMillis() - startTime;
        
        double eventsPerSecond = (eventCount * 1000.0) / duration;
        double msPerEvent = (double) duration / eventCount;
        
        log.info("========================================");
        log.info("BENCHMARK: {} Events", eventCount);
        log.info("========================================");
        log.info("Total time: {} ms", duration);
        log.info("Throughput: {} events/second", String.format("%.2f", eventsPerSecond));
        log.info("Latency: {} ms/event", String.format("%.3f", msPerEvent));
        log.info("========================================");
        
        assertThat(response.getAccepted()).isEqualTo(eventCount);
        assertThat(repository.count()).isEqualTo(eventCount);
    }
    
    private List<MachineEventRequest> createEventBatch(int count, String prefix) {
        List<MachineEventRequest> events = new ArrayList<>();
        
        for (int i = 0; i < count; i++) {
            MachineEventRequest event = new MachineEventRequest(
                    String.format("%s-E%05d", prefix, i),
                    baseTime.minus(Duration.ofMinutes(i % 60)),
                    String.format("M-%03d", i % 10),
                    String.format("Line-%c", 'A' + (i % 5)),
                    "F01",
                    (long) (1000 + (i % 1000)),
                    i % 10
            );
            events.add(event);
        }
        
        return events;
    }
    
    private void warmUp() {
        // Create warm-up events with DIFFERENT prefix to avoid conflicts
        List<MachineEventRequest> warmUpEvents = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            warmUpEvents.add(new MachineEventRequest(
                    "WARMUP-" + System.nanoTime() + "-" + i, // Unique each time
                    baseTime.minus(Duration.ofMinutes(i)),
                    "M-WARMUP",
                    "Line-WARMUP",
                    "F-WARMUP",
                    1000L,
                    0
            ));
        }
        ingestionService.processBatch(new BatchEventRequest(warmUpEvents));
        
        // Clear warm-up data
        repository.deleteAll();
    }
}