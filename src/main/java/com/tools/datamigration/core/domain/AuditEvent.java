package com.tools.datamigration.core.domain;

import java.util.List;

/**
 * Immutable structured audit record describing one migration event.
 *
 * <p>Emitted as a single JSON line to a dedicated audit log so that operators
 * can verify exactly what was migrated without scanning the destination database.
 *
 * <p>Three event types span the full job lifecycle:
 * <ul>
 *   <li>{@link Type#JOB_STARTED}   — once per job, when the worker thread picks it up</li>
 *   <li>{@link Type#CHUNK}         — once per chunk handed to the writer, with sampled PKs and a checksum</li>
 *   <li>{@link Type#JOB_COMPLETED} / {@link Type#JOB_FAILED} — once per job, terminal state</li>
 * </ul>
 *
 * <p>Null fields are omitted from the rendered JSON (Jackson NON_NULL inclusion).
 */
public record AuditEvent(
        Type event,
        String jobId,
        String table,
        String target,
        String operation,
        Integer chunkSeq,
        Integer chunkSize,
        String firstPk,
        String lastPk,
        List<String> pkSamples,
        String checksum,
        Long chunkIntervalMs,
        Long cumulativeRows,
        Long rowsInserted,
        Long rowsFailed,
        Long elapsedMs,
        String errorMessage
) {

    /** Lifecycle phase of the audit event. */
    public enum Type { JOB_STARTED, CHUNK, JOB_COMPLETED, JOB_FAILED }
}
