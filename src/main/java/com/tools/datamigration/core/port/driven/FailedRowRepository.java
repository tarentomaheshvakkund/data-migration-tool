package com.tools.datamigration.core.port.driven;

import com.tools.datamigration.core.domain.FailedRow;

import java.util.List;

/**
 * Outbound port for storing and retrieving per-row migration failures.
 *
 * <p>Rows that cannot be written to the target (due to type-cast errors, constraint
 * violations, or serialisation failures) are accumulated here keyed by {@code jobId}.
 * The current implementation is {@code InMemoryFailedRowRepository}, which is bounded
 * so that a badly-formed file cannot exhaust heap.
 *
 * <p>The repository is intentionally write-append during a job and read-after-complete
 * for the error-download endpoint. No update operation is required.
 */
public interface FailedRowRepository {

    /**
     * Records a failed row for the given job, up to the configured buffer limit.
     * Rows beyond the limit are silently dropped (the count remains accurate
     * because the caller already increments {@code rowsFailed} in the result).
     *
     * @param jobId jobId of the running or completed migration
     * @param row   the failed row to record
     */
    void add(String jobId, FailedRow row);

    /**
     * Returns all buffered failed rows for the given job, in insertion order.
     * Returns an empty list if no failures have been recorded or the jobId is unknown.
     *
     * @param jobId the migration job identifier
     * @return unmodifiable snapshot of failed rows
     */
    List<FailedRow> findAll(String jobId);

    /**
     * Returns the number of failed rows buffered for the given job.
     *
     * @param jobId the migration job identifier
     * @return 0 if the jobId is unknown
     */
    long count(String jobId);

    /**
     * Removes all buffered rows for the given job, freeing heap.
     * Callers should invoke this after the client has downloaded the error report.
     *
     * @param jobId the migration job identifier
     */
    void clear(String jobId);
}
