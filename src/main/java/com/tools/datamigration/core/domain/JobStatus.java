package com.tools.datamigration.core.domain;

/**
 * Lifecycle states for an asynchronous migration job.
 *
 * <p>Transitions:
 * <pre>
 *   PENDING ─► RUNNING ─► COMPLETED
 *                    └─► FAILED
 * </pre>
 *
 * <p>{@link #COMPLETED} and {@link #FAILED} are terminal — once reached the
 * job's row counts and result fields are frozen.
 */
public enum JobStatus {

    /** Job has been submitted but has not yet started executing. */
    PENDING,

    /** Job is currently executing on a background thread. */
    RUNNING,

    /** Job finished successfully. {@code result} is populated. */
    COMPLETED,

    /** Job failed with an exception. {@code errorMessage} is populated. */
    FAILED
}
