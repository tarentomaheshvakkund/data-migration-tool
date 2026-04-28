# Data Migration Tool — Feature Implementation Plan

**Project:** `data-migration`
**Created:** 2026-04-28
**Architecture:** Hexagonal (Ports & Adapters) — Spring Boot 3.4 / Java 21

---

## Current State (Already Built)

| Category | What Exists |
|---|---|
| **Migration sources** | CSV (streaming chunk reader), Kafka (consumer with timestamp window + maxMessages) |
| **Migration targets** | PostgreSQL (COPY protocol), Generic JDBC (batch), Apache Cassandra (async CQL), Redis Lettuce (pipelining), Redis Jedis (sync), Kafka (async producer) |
| **Export sources** | PostgreSQL (COPY TO STDOUT), Cassandra (token-range scan) |
| **Export format** | CSV only |
| **DML operations** | INSERT, UPSERT, UPDATE |
| **Column types** | STRING, UUID, INTEGER, LONG, DOUBLE, BOOLEAN, TIMESTAMP, DATE, JSON, LIST, SET |
| **REST endpoints** | `POST /api/migration/execute`, `POST /api/export/download` |
| **Template system** | YAML-driven, column mapping (`sourceField` → `targetField`), type casting, PK support |
| **Tests** | Full unit test suite for all adapters, use cases, domain, and controllers |

---

## Roadmap Overview

```
Phase 1  →  Phase 2  →  Phase 3  →  Phase 4  →  Phase 5
Async         Live        Failed       Dry-Run    Transform
Jobs          SSE         Rows         Validate   Layer

Phase 6  →  Phase 7  →  Phase 8  →  Phase 9  →  Phase 10
Row           Fan-Out     Template     Export      Metrics
Filtering     Multi-tgt   Mgmt API     Formats     Monitor

HOLD: GCP / Cloud features (BigQuery, GCS, Pub/Sub)
```

---

## Phase 1 — Async Job Tracking

**Status:** 🟡 IN PROGRESS
**Priority:** Highest — large migrations run for minutes, blocking HTTP is unacceptable.

### Problem
`POST /api/migration/execute` blocks until all rows are written. For 10-lakh row jobs this means holding an HTTP connection open for several minutes. No visibility into progress. No way to check if a job is still running.

### Solution
Non-blocking job submission endpoint that returns a `jobId` immediately. A background thread pool runs the actual migration. Callers poll a status endpoint.

### New Files

| File | Package | Purpose |
|---|---|---|
| `JobStatus.java` | `core/domain` | Enum: `PENDING`, `RUNNING`, `COMPLETED`, `FAILED` |
| `MigrationJob.java` | `core/domain` | Domain object holding all job state |
| `JobRepository.java` | `core/port/driven` | Outbound port: save/find/update jobs |
| `SubmitMigrationUseCase.java` | `core/port/driving` | Inbound port: submit async job, return jobId |
| `InMemoryJobRepository.java` | `adapter/driven/repository` | ConcurrentHashMap-backed implementation |
| `AsyncMigrationService.java` | `core/usecase` | Orchestrates async submission and execution |

### Changed Files

| File | Change |
|---|---|
| `AsyncConfig.java` | Add `migrationTaskExecutor` bean (separate from existing `exportTaskExecutor`) |
| `MigrationService.java` | Accept `JobRepository`; update `rowsProcessed` after each chunk via `DataSourcePort.getTotalRowsRead()` |
| `MigrationController.java` | Add `POST /submit`, `GET /status/{jobId}`, `GET /jobs` endpoints |
| `AdapterConfig.java` | Register `InMemoryJobRepository` and `AsyncMigrationService` beans |
| `ServerProperties.java` | Add `migrationAsyncCorePoolSize`, `migrationAsyncMaxPoolSize` |
| `Constants.java` | Add property keys and message strings for async job feature |
| `application.properties` | Add `migration.async.core-pool-size=4`, `migration.async.max-pool-size=10` |

### `MigrationJob` Fields

```
jobId            : String (UUID)
status           : JobStatus
templateName     : String
sourceType       : SourceType
targetType       : TargetType
submittedAt      : Instant
startedAt        : Instant (null until RUNNING)
completedAt      : Instant (null until terminal state)
rowsProcessed    : long (updated per chunk)
totalRowsEstimate: long (estimated from file size)
result           : MigrationResult (null until COMPLETED)
errorMessage     : String (null unless FAILED)
tempFilePath     : String (path to temp CSV on disk, cleaned up after job)
```

### State Transitions

```
          submit()
PENDING ──────────► RUNNING ──────────► COMPLETED
                       │
                       └──────────────► FAILED
```

### New REST Endpoints

| Method | Path | Description | Response |
|---|---|---|---|
| `POST` | `/api/migration/submit` | Submit async job, returns immediately | `{ jobId, status: PENDING }` |
| `GET` | `/api/migration/status/{jobId}` | Get current job state | `MigrationJob` or 404 |
| `GET` | `/api/migration/jobs` | List all jobs (most recent first) | `List<MigrationJob>` |

### Key Design Decision — Temp File
The uploaded `MultipartFile` input stream closes when the HTTP request ends. The async thread would fail trying to read a closed stream. **Solution:** save the CSV bytes to a temp file (`/tmp/datamigration-jobs/<jobId>.csv`) synchronously before submitting to the thread pool. The temp file is deleted after the job completes or fails.

### Tests to Add

| Test Class | What to Test |
|---|---|
| `MigrationJobTest` | Field defaults, state field nullability per status |
| `AsyncMigrationServiceTest` | Submit returns a jobId; job transitions PENDING→RUNNING→COMPLETED; FAILED on exception |
| `MigrationControllerAsyncTest` | `POST /submit` → 200 + jobId; `GET /status/{known}` → 200; `GET /status/{unknown}` → 404; `GET /jobs` → list |

---

## Phase 2 — Live Progress Streaming (SSE)

**Status:** ⬜ NOT STARTED
**Depends on:** Phase 1 (MigrationJob, JobRepository)

### Problem
Polling `/status/{jobId}` gives snapshots but can't show a live progress bar or rows/sec throughput.

### Solution
Server-Sent Events endpoint that pushes progress updates every second until the job reaches a terminal state.

### New Files

| File | Package | Purpose |
|---|---|---|
| `ProgressEvent.java` | `core/domain` | Record: `rowsProcessed`, `totalEstimate`, `percentComplete`, `rowsPerSecond`, `status` |
| `JobProgressController.java` | `adapter/driving/rest` | SSE endpoint |

### New REST Endpoints

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/migration/progress/{jobId}` | SSE stream of `ProgressEvent` objects |

### SSE Event Payload (JSON)
```json
{
  "jobId": "abc-123",
  "rowsProcessed": 450000,
  "totalEstimate": 1000000,
  "percentComplete": 45.0,
  "rowsPerSecond": 85000,
  "status": "RUNNING",
  "elapsedSeconds": 5
}
```

### Behavior
- Polls `JobRepository` every 1 second
- Closes the SSE stream automatically when status is `COMPLETED` or `FAILED`
- Returns 404 if jobId not found
- No new Spring dependencies — uses `SseEmitter` from `spring-webmvc`

### Tests to Add
- `JobProgressControllerTest` — SSE stream emits at least one event, closes on COMPLETED/FAILED, returns 404 for unknown jobId

---

## Phase 3 — Failed Row Reporting

**Status:** ⬜ NOT STARTED
**Depends on:** Phase 1

### Problem
Currently rows that fail to write are counted in `rowsFailed` but discarded silently. No way to know which rows failed or why.

### Solution
Accumulate failed rows in a bounded buffer per job. Expose a download endpoint to get them as a CSV.

### New Files

| File | Package | Purpose |
|---|---|---|
| `FailedRow.java` | `core/domain` | Record: `rowIndex`, `sourceData` (Map), `errorMessage` |
| `FailedRowRepository.java` | `core/port/driven` | Port: `add(jobId, row)`, `findAll(jobId)`, `count(jobId)` |
| `InMemoryFailedRowRepository.java` | `adapter/driven/repository` | ConcurrentHashMap + bounded list (default 10,000 rows max) |

### Changed Files

| File | Change |
|---|---|
| `DataWritePort` adapters | Catch per-row exceptions, call `FailedRowRepository.add()` instead of silently incrementing counter |
| `AdapterConfig.java` | Register `InMemoryFailedRowRepository` |
| `MigrationController.java` | Add `GET /api/migration/errors/{jobId}` streaming CSV download |
| `Constants.java` | Add `MAX_FAILED_ROW_BUFFER` constant and property key |
| `application.properties` | Add `migration.failed-row-buffer=10000` |

### New REST Endpoint

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/migration/errors/{jobId}` | Stream failed rows as CSV download |

### Failed Row CSV Format
```
rowIndex,errorMessage,<all source column headers...>
1042,Cannot cast 'abc' to UUID,abc,John Doe,ACTIVE,...
```

---

## Phase 4 — Dry-Run / Validation Mode

**Status:** ⬜ NOT STARTED

### Problem
Running a migration against the real DB to discover a column mismatch or type error on row 500,000 wastes time and leaves partial data.

### Solution
A validation-only endpoint that reads the first N rows (default 1,000), runs all type casts and nullability checks, and reports problems without writing anything.

### New Files

| File | Package | Purpose |
|---|---|---|
| `ValidationReport.java` | `core/domain` | Record: `totalChecked`, `typeErrors`, `nullErrors`, `duplicatePKs`, `badRows` sample |
| `BadRowSample.java` | `core/domain` | Record: `rowIndex`, `column`, `value`, `reason` |
| `ValidateTemplateUseCase.java` | `core/port/driving` | Inbound port |
| `ValidationService.java` | `core/usecase` | Reads N rows, runs checks, returns report |

### New REST Endpoint

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/migration/validate` | Same multipart as /execute, returns ValidationReport |

### Validation Checks
1. All non-nullable columns have a value in every source row
2. Every value can be cast to its declared `ColumnType`
3. No duplicate primary key values in the sample
4. All declared `sourceField` names exist as headers in the CSV

---

## Phase 5 — Data Transformation Layer

**Status:** ⬜ NOT STARTED

### Problem
Real-world CSVs have dirty data — extra whitespace, inconsistent casing, "Y"/"N" booleans, etc. Callers must pre-process files before using the tool.

### Solution
Optional per-column transform config in the YAML template, applied in the pipeline between reading and writing.

### YAML Template Addition
```yaml
columns:
  - targetField: status
    sourceField: status
    type: STRING
    transform:
      uppercase: true
      valueMap:
        "active": "ACTIVE"
        "inactive": "INACTIVE"

  - targetField: name
    sourceField: name
    type: STRING
    transform:
      trim: true
      defaultValue: "UNKNOWN"

  - targetField: code
    sourceField: code
    type: STRING
    transform:
      regexReplace:
        pattern: "\\s+"
        replacement: "_"
```

### New Files

| File | Package | Purpose |
|---|---|---|
| `ColumnTransform.java` | `core/domain` | Config object parsed from YAML `transform` block |
| `ColumnTransformer.java` | `core/util` | Stateless utility; applies transforms to a raw string value |

### Changed Files

| File | Change |
|---|---|
| `ColumnDefinition.java` | Add optional `transform: ColumnTransform` field |
| Pipeline (between source and writer) | Call `ColumnTransformer.apply(value, transform)` before type casting |

### Supported Transforms (in application order)
1. `trim` — strip leading/trailing whitespace
2. `lowercase` / `uppercase` — case conversion
3. `valueMap` — discrete value replacement (`Map<String, String>`)
4. `regexReplace` — regex find-and-replace (`pattern`, `replacement`)
5. `defaultValue` — used when value is null or blank after above steps

---

## Phase 6 — Row Filtering

**Status:** ⬜ NOT STARTED

### Problem
Migrations often need to migrate only a subset of rows (e.g. `status = ACTIVE`, records after a date). Currently callers must pre-filter CSVs manually.

### Solution
Optional `filters` block in the YAML template evaluated per chunk, before writing.

### YAML Template Addition
```yaml
filters:
  - column: status
    operator: EQUALS
    value: "ACTIVE"
  - column: created_at
    operator: AFTER
    value: "2025-01-01"
  - column: email
    operator: IS_NOT_NULL
```

### New Files

| File | Package | Purpose |
|---|---|---|
| `FilterOperator.java` | `core/domain` | Enum: `EQUALS`, `NOT_EQUALS`, `CONTAINS`, `STARTS_WITH`, `ENDS_WITH`, `IS_NULL`, `IS_NOT_NULL`, `BEFORE`, `AFTER`, `GT`, `LT` |
| `RowFilterDefinition.java` | `core/domain` | Config object: `column`, `operator`, `value` |
| `RowFilter.java` | `core/util` | Applies filter list to a row map; returns `true` if row should be written |

### Changed Files

| File | Change |
|---|---|
| `MigrationTemplate.java` | Add `List<RowFilterDefinition> filters` field |
| Pipeline | Apply `RowFilter.matches(row, filters)` after reading chunk, before write |
| `MigrationResult` / logs | Add `rowsFiltered` count to result and log output |

---

## Phase 7 — Multi-Target Fan-Out

**Status:** ⬜ NOT STARTED

### Problem
A common requirement is to write the same migration data to two targets simultaneously (e.g. Postgres + Kafka for event sourcing). Currently requires running two separate jobs.

### Solution
Optional `targets` list in YAML template. A new `FanOutDataWriteAdapter` writes to all targets in parallel using `CompletableFuture`.

### YAML Template Addition
```yaml
# Single target (existing — backward compatible):
targetType: DATABASE

# Multi-target (new):
targets:
  - type: DATABASE
  - type: KAFKA
    kafka:
      topic: records-events
      eventType: RECORD_UPSERTED
  - type: CASSANDRA
    cassandra:
      keyspace: archive
      contactPoints:
        - "localhost:9042"
```

### New Files

| File | Package | Purpose |
|---|---|---|
| `TargetDefinition.java` | `core/domain` | Per-target config: `type`, `kafka`, `cassandra`, `redis` overrides |
| `FanOutDataWriteAdapter.java` | `adapter/driven/routing` | Writes to all targets in parallel; aggregates results |
| `FanOutMigrationResult.java` | `core/domain` | Map of `targetType → MigrationResult` |

### Changed Files

| File | Change |
|---|---|
| `MigrationTemplate.java` | Add `List<TargetDefinition> targets`; `targetType` remains for backward compat |
| `RoutingDataWriteAdapter.java` | Detect multi-target mode, delegate to `FanOutDataWriteAdapter` |

---

## Phase 8 — Template Management API

**Status:** ⬜ NOT STARTED

### Problem
Every migration call requires uploading the YAML template as a file. For recurring jobs (e.g. nightly sync), this is cumbersome and error-prone.

### Solution
Server-side template storage. Upload once, reference by name forever.

### New Files

| File | Package | Purpose |
|---|---|---|
| `TemplateStore.java` | `core/port/driven` | Port: `save`, `findByName`, `findAll`, `delete` |
| `FileSystemTemplateStore.java` | `adapter/driven/repository` | Stores YAML files in configurable directory |
| `TemplateController.java` | `adapter/driving/rest` | CRUD REST endpoints |

### New REST Endpoints

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/templates` | Upload and store a named template |
| `GET` | `/api/templates` | List all stored template names + metadata |
| `GET` | `/api/templates/{name}` | Download template YAML |
| `DELETE` | `/api/templates/{name}` | Delete a stored template |
| `POST` | `/api/migration/execute-template/{name}` | Run stored template with just a data file |
| `POST` | `/api/migration/submit-template/{name}` | Async submit with stored template |

### Changed Files

| File | Change |
|---|---|
| `ServerProperties.java` | Add `templates.storage-dir` property |
| `application.properties` | Add `templates.storage-dir=/tmp/datamigration-templates` |

---

## Phase 9 — New Export Formats

**Status:** ⬜ NOT STARTED

### Problem
Export only produces CSV. Downstream BI tools, data pipelines, and analytics systems often prefer JSON or NDJSON.

### Solution
Add `format` field to the export YAML template. Implement streaming writers for each format.

### YAML Template Addition
```yaml
sourceType: POSTGRESQL
tableName: records
format: NDJSON      # CSV (default) | JSON | NDJSON
batchSize: 50000
```

### New Files

| File | Package | Purpose |
|---|---|---|
| `ExportFormat.java` | `core/domain` | Enum: `CSV`, `JSON`, `NDJSON` |
| `ExportWriter.java` | `core/port/driven` | Port: streaming writer interface |
| `CsvExportWriter.java` | `adapter/driven/export` | Existing CSV logic extracted |
| `JsonExportWriter.java` | `adapter/driven/export` | Streams JSON array `[{},{}]` |
| `NdjsonExportWriter.java` | `adapter/driven/export` | One JSON object per line |

### Changed Files

| File | Change |
|---|---|
| `ExportRequest.java` | Add `ExportFormat format` field (default CSV) |
| `ExportController.java` | Set `Content-Type` and file extension based on format |
| `ExportService.java` | Select `ExportWriter` impl based on `request.getFormat()` |

---

## Phase 10 — Metrics & Monitoring

**Status:** ⬜ NOT STARTED

### Problem
No visibility into throughput, error rates, or job durations in production.

### Solution
Spring Boot Actuator + Micrometer metrics exposed at `/actuator/prometheus`.

### Dependencies to Add (pom.xml)
```xml
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
<dependency>
  <groupId>io.micrometer</groupId>
  <artifactId>micrometer-registry-prometheus</artifactId>
</dependency>
```

### Metrics to Emit

| Metric Name | Type | Tags |
|---|---|---|
| `migration.rows.written` | Counter | `target` (DATABASE/KAFKA/CASSANDRA/REDIS) |
| `migration.rows.failed` | Counter | `target` |
| `migration.rows.filtered` | Counter | — |
| `migration.job.duration` | Timer | `target`, `operation` |
| `migration.jobs.active` | Gauge | — |
| `export.rows.exported` | Counter | `source` (POSTGRESQL/CASSANDRA) |
| `export.duration` | Timer | `source`, `format` |

### New Files

| File | Package | Purpose |
|---|---|---|
| `MigrationMetrics.java` | `infrastructure/metrics` | Centralized Micrometer counter/timer registration |

### New Actuator Endpoints (auto-exposed)

| Endpoint | Purpose |
|---|---|
| `/actuator/health` | Liveness/readiness |
| `/actuator/prometheus` | Prometheus scrape target |
| `/actuator/info` | App version/build info |

---

## HOLD — GCP / Cloud Migration

**Status:** ⏸ ON HOLD — resume when GCP learning is complete.

### Planned Features

| Feature | Details |
|---|---|
| GCS as CSV source | `sourceType: GCS` — stream CSV from `gs://bucket/path/file.csv` |
| BigQuery as write target | `targetType: BIGQUERY` — load rows via BigQuery Storage Write API |
| BigQuery as export source | `sourceType: BIGQUERY` — read table via BigQuery Read API |
| Pub/Sub as source/target | Alternative to Kafka on GCP |
| Cloud SQL | Already works — PostgreSQL JDBC adapter with Cloud SQL Auth Proxy |

### Dependencies Needed (when ready)
```xml
<dependency>
  <groupId>com.google.cloud</groupId>
  <artifactId>google-cloud-storage</artifactId>
</dependency>
<dependency>
  <groupId>com.google.cloud</groupId>
  <artifactId>google-cloud-bigquery</artifactId>
</dependency>
```

---

## Implementation Order

| # | Phase | Depends On | Effort |
|---|---|---|---|
| 1 | Async Job Tracking | — | Medium |
| 2 | Live Progress Streaming | Phase 1 | Small |
| 3 | Failed Row Reporting | Phase 1 | Small |
| 4 | Dry-Run / Validation | — | Medium |
| 5 | Data Transformation | — | Medium |
| 6 | Row Filtering | — | Small |
| 7 | Multi-Target Fan-Out | — | Medium |
| 8 | Template Management API | — | Medium |
| 9 | New Export Formats | — | Small |
| 10 | Metrics & Monitoring | All phases | Small |
| — | GCP / Cloud (HOLD) | 10 | Large |
