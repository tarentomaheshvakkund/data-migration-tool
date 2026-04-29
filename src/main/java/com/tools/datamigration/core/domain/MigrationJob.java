package com.tools.datamigration.core.domain;

import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Mutable domain object that tracks the full lifecycle of an asynchronous
 * migration job submitted via {@code POST /api/migration/submit}.
 *
 * <p>State is updated by {@code AsyncMigrationService} as the job progresses
 * (PENDING → RUNNING → COMPLETED|FAILED) and is read by the status endpoint.
 *
 * <p>This class is intentionally mutable (not a record) because:
 * <ul>
 *   <li>{@code rowsProcessed} is updated continuously by a progress poller</li>
 *   <li>Status transitions populate timestamps and result fields incrementally</li>
 * </ul>
 *
 * <p>All mutations happen on a single background worker thread; reads from the
 * REST status endpoint use the underlying {@code ConcurrentHashMap} in the
 * repository for safe publication of the latest snapshot.
 */
@Getter
@Setter
public class MigrationJob {

    /** Globally unique job identifier (UUID v4 string). */
    private String jobId;

    /** Current lifecycle state. Never null. */
    private JobStatus status;

    /** Original template filename uploaded by the client (informational). */
    private String templateName;

    /** Source type from the parsed template (CSV, KAFKA). */
    private SourceType sourceType;

    /** Target type from the parsed template (DATABASE, KAFKA, CASSANDRA, REDIS). */
    private TargetType targetType;

    /** Wall-clock instant the job was accepted by the server. */
    private Instant submittedAt;

    /** Wall-clock instant the worker thread picked up the job. Null while PENDING. */
    private Instant startedAt;

    /** Wall-clock instant the job reached a terminal state. Null until COMPLETED/FAILED. */
    private Instant completedAt;

    /** Rows consumed from the source so far (updated by progress poller). */
    private long rowsProcessed;

    /**
     * Best-effort estimate of the total source rows, derived from CSV byte size
     * (~100 bytes/row). 0 for Kafka sources or when unknown.
     */
    private long totalRowsEstimate;

    /** Final result. Null until status == COMPLETED. */
    private MigrationResult result;

    /** Failure description. Null unless status == FAILED. */
    private String errorMessage;

    /** Path to the temp CSV file used as input (deleted on terminal state). */
    private String tempFilePath;

    /**
     * Factory creating a fresh PENDING job with a generated jobId and
     * {@code submittedAt} = now.
     */
    public static MigrationJob newPending(String templateName,
                                          SourceType sourceType,
                                          TargetType targetType) {
        Objects.requireNonNull(templateName, "templateName must not be null");
        Objects.requireNonNull(sourceType, "sourceType must not be null");
        Objects.requireNonNull(targetType, "targetType must not be null");
        MigrationJob job = new MigrationJob();
        job.jobId = UUID.randomUUID().toString();
        job.status = JobStatus.PENDING;
        job.templateName = templateName;
        job.sourceType = sourceType;
        job.targetType = targetType;
        job.submittedAt = Instant.now();
        return job;
    }
}
