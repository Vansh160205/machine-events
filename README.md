# Machine Event Ingestion System

A production-quality backend system for ingesting machine events from a factory floor and exposing analytical APIs.

Built with **Java 17** and **Spring Boot 3.2**.

---

## 📋 Table of Contents

1. [Quick Start](#-quick-start)
2. [Architecture Overview](#-architecture-overview)
3. [API Documentation](#-api-documentation)
4. [Data Model](#-data-model)
5. [Core Business Logic](#-core-business-logic)
6. [Thread Safety](#-thread-safety)
7. [Performance](#-performance)
8. [Testing](#-testing)
9. [Design Decisions](#-design-decisions)
10. [Edge Cases & Assumptions](#-edge-cases--assumptions)
11. [Future Improvements](#-future-improvements)

---

## 🚀 Quick Start

### Prerequisites

- Java 17 or higher
- Maven 3.6 or higher

### Build and Run

```bash
# Clone the repository
git clone <repository-url>
cd machine-events

# Build the project
mvn clean install

# Run the application
mvn spring-boot:run
```

The application starts on `http://localhost:8080`

### Verify It's Running

```bash
# Health check - should return empty stats
curl "http://localhost:8080/stats?machineId=M-001&start=2026-01-01T00:00:00Z&end=2026-12-31T23:59:59Z"
```

### Access H2 Database Console

- URL: `http://localhost:8080/h2-console`
- JDBC URL: `jdbc:h2:file:./data/machineevents`
- Username: `sa`
- Password: (leave empty)

---

## 🏗 Architecture Overview

### System Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                        REST Controllers                          │
│  ┌─────────────────────┐    ┌─────────────────────────────────┐ │
│  │   EventController   │    │        StatsController          │ │
│  │  POST /events/batch │    │  GET /stats                     │ │
│  └──────────┬──────────┘    │  GET /stats/top-defect-lines    │ │
│             │               └──────────────┬──────────────────┘ │
└─────────────┼──────────────────────────────┼────────────────────┘
              │                              │
              ▼                              ▼
┌─────────────────────────────────────────────────────────────────┐
│                         Service Layer                            │
│  ┌─────────────────────┐  ┌─────────────┐  ┌─────────────────┐  │
│  │ EventIngestionSvc   │  │ StatsService│  │ ValidationSvc   │  │
│  │ - Deduplication     │  │ - Aggregates│  │ - Duration check│  │
│  │ - Update logic      │  │ - Rates     │  │ - Future time   │  │
│  │ - Batch processing  │  │ - Status    │  │                 │  │
│  └──────────┬──────────┘  └──────┬──────┘  └─────────────────┘  │
│             │                    │                               │
│  ┌──────────▼──────────────────────────────────────────────────┐│
│  │              EventPersistenceHelper                         ││
│  │              - Transaction isolation                        ││
│  │              - Conflict handling                            ││
│  └──────────────────────────┬──────────────────────────────────┘│
└─────────────────────────────┼───────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────────┐
│                      Repository Layer                            │
│  ┌─────────────────────────────────────────────────────────────┐│
│  │                 MachineEventRepository                      ││
│  │  - CRUD operations                                          ││
│  │  - Optimized aggregation queries                            ││
│  │  - Batch lookups for deduplication                          ││
│  └─────────────────────────────────────────────────────────────┘│
└─────────────────────────────┼───────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────────┐
│                         H2 Database                              │
│  ┌─────────────────────────────────────────────────────────────┐│
│  │  machine_events table                                       ││
│  │  - idx_event_id (unique)                                    ││
│  │  - idx_machine_time (composite)                             ││
│  │  - idx_factory_line_time (composite)                        ││
│  └─────────────────────────────────────────────────────────────┘│
└─────────────────────────────────────────────────────────────────┘
```

### Package Structure

```
com.example.machine_events/
├── MachineEventsApplication.java    # Entry point
├── config/
│   └── ClockConfig.java             # Clock bean for testability
├── controller/
│   ├── EventController.java         # POST /events/batch
│   ├── StatsController.java         # GET /stats endpoints
│   └── GlobalExceptionHandler.java  # Unified error handling
├── dto/
│   ├── BatchEventRequest.java       # Batch input
│   ├── BatchEventResponse.java      # Batch result
│   ├── MachineEventRequest.java     # Single event input
│   ├── MachineStatsResponse.java    # Stats output
│   ├── TopDefectLineResponse.java   # Top lines output
│   └── ErrorResponse.java           # Error format
├── entity/
│   └── MachineEvent.java            # JPA entity
├── repository/
│   └── MachineEventRepository.java  # Data access
└── service/
    ├── EventIngestionService.java   # Batch processing logic
    ├── EventPersistenceHelper.java  # Transaction management
    ├── EventValidationService.java  # Validation rules
    ├── StatsService.java            # Statistics calculation
    └── ValidationResult.java        # Validation outcome
```

---

## 📡 API Documentation

### 1. POST `/events/batch`

Ingests a batch of machine events with deduplication and validation.

#### Request

```json
{
  "events": [
    {
      "eventId": "E-123",
      "eventTime": "2026-01-15T10:12:03.123Z",
      "machineId": "M-001",
      "lineId": "Line-A",
      "factoryId": "F01",
      "durationMs": 4312,
      "defectCount": 3
    }
  ]
}
```

#### Response

```json
{
  "accepted": 10,
  "deduped": 2,
  "updated": 1,
  "rejected": 3,
  "rejectionDetails": [
    {
      "eventId": "E-456",
      "reason": "durationMs must be >= 0, got -100"
    }
  ]
}
```

#### Response Codes

| Code | Meaning |
|------|---------|
| 200 | Batch processed (check response for details) |
| 400 | Invalid request format |

#### cURL Example

```bash
curl -X POST http://localhost:8080/events/batch \
  -H "Content-Type: application/json" \
  -d '{
    "events": [
      {
        "eventId": "E-001",
        "eventTime": "2026-01-15T10:00:00Z",
        "machineId": "M-001",
        "lineId": "Line-A",
        "factoryId": "F01",
        "durationMs": 5000,
        "defectCount": 3
      }
    ]
  }'
```

---

### 2. GET `/stats`

Returns statistics for a machine within a time window.

#### Parameters

| Parameter | Required | Description |
|-----------|----------|-------------|
| `machineId` | Yes | Machine identifier |
| `start` | Yes | Inclusive start time (ISO 8601) |
| `end` | Yes | Exclusive end time (ISO 8601) |

#### Response

```json
{
  "machineId": "M-001",
  "eventsCount": 150,
  "defectsCount": 45,
  "avgDefectRate": 1.875,
  "status": "Healthy"
}
```

#### Status Values

| Status | Condition |
|--------|-----------|
| `Healthy` | avgDefectRate < 2.0 |
| `Warning` | avgDefectRate >= 2.0 |

#### cURL Example

```bash
curl "http://localhost:8080/stats?machineId=M-001&start=2026-01-15T00:00:00Z&end=2026-01-16T00:00:00Z"
```

---

### 3. GET `/stats/top-defect-lines`

Returns top production lines by defect count for a factory.

#### Parameters

| Parameter | Required | Default | Description |
|-----------|----------|---------|-------------|
| `factoryId` | Yes | - | Factory identifier |
| `from` | Yes | - | Inclusive start time |
| `to` | Yes | - | Exclusive end time |
| `limit` | No | 10 | Max results (1-100) |

#### Response

```json
[
  {
    "lineId": "Line-A",
    "totalDefects": 150,
    "eventCount": 1000,
    "defectsPercent": 15.00
  },
  {
    "lineId": "Line-B",
    "totalDefects": 120,
    "eventCount": 800,
    "defectsPercent": 15.00
  }
]
```

#### cURL Example

```bash
curl "http://localhost:8080/stats/top-defect-lines?factoryId=F01&from=2026-01-15T00:00:00Z&to=2026-01-16T00:00:00Z&limit=5"
```

---

## 💾 Data Model

### MachineEvent Entity

```java
@Entity
@Table(name = "machine_events")
public class MachineEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;                  // Database PK
    
    @Column(unique = true)
    private String eventId;           // Business ID (for dedup)
    
    private Instant eventTime;        // When event occurred
    private Instant receivedTime;     // When backend received it
    private String machineId;         // Machine identifier
    private String lineId;            // Production line
    private String factoryId;         // Factory identifier
    private Long durationMs;          // Event duration
    private Integer defectCount;      // Defects (-1 = exclude from stats)
}
```

### Database Indexes

| Index | Columns | Purpose |
|-------|---------|---------|
| `idx_event_id` | `eventId` (unique) | Fast deduplication lookup |
| `idx_machine_time` | `machineId, eventTime` | Stats queries by machine |
| `idx_factory_line_time` | `factoryId, lineId, eventTime` | Top defect lines query |

### Why These Indexes?

1. **idx_event_id**: Every incoming event needs O(1) duplicate check
2. **idx_machine_time**: Stats query filters by machine + time range
3. **idx_factory_line_time**: Top lines query filters by factory, groups by line

---

## ⚙ Core Business Logic

### Deduplication & Update Flow

```
Incoming Event (eventId: "E-001")
         │
         ▼
┌──────────────────────────┐
│ Event exists in database?│
└──────────────────────────┘
         │
    ┌────┴────┐
    │         │
   NO        YES
    │         │
    ▼         ▼
 INSERT   ┌────────────────┐
(accepted)│ Same payload?  │
          └────────────────┘
               │
          ┌────┴────┐
          │         │
         YES       NO
          │         │
          ▼         ▼
       DEDUPE   ┌─────────────────┐
                │ Newer received? │
                └─────────────────┘
                     │
                ┌────┴────┐
                │         │
               YES       NO
                │         │
                ▼         ▼
             UPDATE    IGNORE
                      (deduped)
```

### Validation Rules

| Rule | Constraint | Rejection Message |
|------|------------|-------------------|
| Duration minimum | >= 0 ms | "durationMs must be >= 0" |
| Duration maximum | <= 21,600,000 ms (6 hours) | "durationMs must be <= 21600000" |
| Future time | <= now + 15 minutes | "eventTime cannot be more than 15 minutes in the future" |

### Special Value: defectCount = -1

- **Stored**: Yes, the event is persisted
- **Counted in eventsCount**: Yes
- **Counted in defectsCount**: No (excluded from sum)
- **Use case**: Event occurred but defect count unknown/invalid

---

## 🔒 Thread Safety

### Concurrency Challenges

1. **Duplicate inserts**: Two threads try to insert same eventId
2. **Race conditions**: Check-then-insert patterns are not atomic
3. **Session corruption**: Failed transactions can corrupt Hibernate session

### Solutions Implemented

#### 1. Database Unique Constraint

```java
@Column(unique = true)
private String eventId;
```
- Database enforces uniqueness
- Even if race condition occurs, constraint prevents duplicates

#### 2. Transaction Isolation (REQUIRES_NEW)

```java
@Service
public class EventPersistenceHelper {
    
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean trySaveEvent(MachineEvent event) {
        // Each save in its own transaction
        // Failure doesn't corrupt main session
    }
}
```

#### 3. Graceful Conflict Handling

```java
try {
    repository.saveAll(events);  // Optimistic batch
} catch (DataIntegrityViolationException e) {
    return saveEventsIndividually(events);  // Fallback
}
```

### Thread Safety Tests

```java
@Test
void concurrentDuplicateEvents_properDeduplication() {
    // 10 threads submit same 50 events simultaneously
    // Result: exactly 50 events in database (no duplicates)
}
```

---

## ⚡ Performance

### Benchmark Results

| Metric | Target | Achieved |
|--------|--------|----------|
| 1000 events batch | < 1 second | ✅ ~250ms |
| Throughput | > 1000 events/sec | ✅ ~4000 events/sec |
| Stats query (10K events) | < 10ms | ✅ < 1ms |

### Performance Optimizations

#### 1. Batch Lookup for Deduplication

```java
// Instead of N queries:
for (event : events) {
    repository.findByEventId(event.getEventId());  // N queries
}

// Single query:
repository.findByEventIdIn(eventIds);  // 1 query
```

#### 2. Database-Level Aggregation

```java
// Instead of loading all rows:
List<MachineEvent> events = repository.findAll();
long sum = events.stream().mapToInt(e -> e.getDefectCount()).sum();

// Database does the work:
@Query("SELECT COALESCE(SUM(e.defectCount), 0) FROM MachineEvent e WHERE ...")
long sumDefects(...);
```

#### 3. Optimized Indexes

- Composite indexes serve both WHERE and ORDER BY
- Index order matches query pattern (equality before range)

See [BENCHMARK.md](BENCHMARK.md) for detailed performance data.

---

## 🧪 Testing

### Test Categories

| Category | Count | Purpose |
|----------|-------|---------|
| Unit Tests | ~40 | Validation logic, business rules |
| Integration Tests | ~50 | Service + Repository + Database |
| Controller Tests | ~15 | HTTP layer, request/response |
| Concurrency Tests | ~10 | Thread safety verification |
| Performance Tests | ~8 | Benchmark requirements |

### Run Tests

```bash
# All tests
mvn clean test

# Specific test class
mvn test -Dtest=EventIngestionServiceTest

# Only concurrency tests
mvn test -Dtest=ConcurrencyTest

# Only benchmarks
mvn test -Dtest=PerformanceBenchmarkTest
```

### Key Test Scenarios

1. ✅ Identical duplicate eventId → deduped
2. ✅ Different payload + newer receivedTime → update
3. ✅ Different payload + older receivedTime → ignored
4. ✅ Invalid duration rejected
5. ✅ Future eventTime rejected
6. ✅ defectCount = -1 ignored in defect totals
7. ✅ start/end boundary correctness (inclusive/exclusive)
8. ✅ Thread-safety with 5-20 concurrent threads

---

## 🎯 Design Decisions

### Why H2 Database?

| Consideration | Decision |
|---------------|----------|
| Zero setup | ✅ No external database needed |
| Interview-friendly | ✅ Runs anywhere, instant startup |
| Production path | Can switch to PostgreSQL with minimal changes |

### Why No Lombok?

| Consideration | Decision |
|---------------|----------|
| Explainability | ✅ No "magic" to explain |
| Debuggability | ✅ Can set breakpoints in getters |
| Dependencies | ✅ One less dependency |

### Why Constructor Injection?

```java
// Used:
public EventIngestionService(Repository repo, ValidationService validation) {
    this.repo = repo;
    this.validation = validation;
}

// Not used:
@Autowired
private Repository repo;
```

| Benefit |
|---------|
| Explicit dependencies |
| Easier to test (pass mocks in constructor) |
| Immutable after construction |
| Fails fast if dependency missing |

### Why Separate DTOs from Entities?

| Layer | Class | Purpose |
|-------|-------|---------|
| API | `MachineEventRequest` | Input validation, no `id` field |
| API | `MachineStatsResponse` | Output format, computed fields |
| Persistence | `MachineEvent` | Database mapping, `id` field |

Benefits:
- API can evolve independently from database schema
- Security: internal fields not accidentally exposed
- Clarity: each class has single responsibility

### Why Clock Injection?

```java
public EventValidationService(Clock clock) {
    this.clock = clock;
}
```

| Benefit |
|---------|
| Tests use fixed clock for predictable results |
| No flaky tests due to timing |
| Easy to test "future time" scenarios |

---

## 🔍 Edge Cases & Assumptions

### Edge Cases Handled

| Scenario | Handling |
|----------|----------|
| Empty batch | Returns all zeros, no error |
| All events rejected | Returns with rejection details |
| Duplicate eventIds in same batch | Last occurrence wins |
| defectCount = -1 | Stored, excluded from stats |
| Zero events in time window | Returns 0 counts, "Healthy" status |
| start == end | Error: start must be before end |
| Concurrent duplicate inserts | Handled gracefully as dedup |

### Assumptions

1. **eventId uniqueness**: Assumed globally unique from source system
2. **Clock synchronization**: Servers have reasonably synchronized clocks
3. **Batch size**: No explicit limit (tested up to 5000)
4. **Data retention**: No automatic cleanup (would add in production)
5. **Authentication**: Not implemented (would add in production)

### Time Window Convention

```
[start, end)  =  start inclusive, end exclusive
```

Example: `start=10:00, end=11:00`
- ✅ Includes: 10:00:00.000
- ✅ Includes: 10:59:59.999
- ❌ Excludes: 11:00:00.000

---

## 🚀 Future Improvements

### With More Time

1. **Authentication & Authorization**
   ```java
   @PreAuthorize("hasRole('FACTORY_OPERATOR')")
   public BatchEventResponse processBatch(...)
   ```

2. **Rate Limiting**
   ```java
   @RateLimiter(name = "batchIngestion", fallbackMethod = "rateLimitFallback")
   ```

3. **Caching for Stats**
   ```java
   @Cacheable(value = "machineStats", key = "#machineId + #start + #end")
   public MachineStatsResponse getMachineStats(...)
   ```

4. **Async Processing**
   ```java
   @Async
   public CompletableFuture<BatchEventResponse> processAsync(...)
   ```

5. **Database Improvements**
   - Connection pooling tuning (HikariCP)
   - Hibernate batch insert optimization
   - Table partitioning by time

6. **Observability**
   - Metrics (Micrometer + Prometheus)
   - Distributed tracing (Sleuth/Zipkin)
   - Structured logging (JSON format)

7. **API Enhancements**
   - Pagination for large result sets
   - Filtering options for stats
   - WebSocket for real-time updates

8. **Production Hardening**
   - Health checks and readiness probes
   - Graceful shutdown
   - Circuit breaker for external dependencies

---

## 📚 References

- [Spring Boot Documentation](https://docs.spring.io/spring-boot/docs/current/reference/html/)
- [Spring Data JPA](https://docs.spring.io/spring-data/jpa/docs/current/reference/html/)
- [H2 Database](https://www.h2database.com/html/main.html)

---

## 📝 License

This project is for educational/interview purposes.

