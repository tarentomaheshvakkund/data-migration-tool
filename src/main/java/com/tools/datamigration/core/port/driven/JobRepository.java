package com.tools.datamigration.core.port.driven;

import com.tools.datamigration.core.domain.MigrationJob;

import java.util.List;
import java.util.Optional;

/**
 * Outbound port for persisting and retrieving asynchronous migration jobs.
 *
 * <p>The default implementation is in-memory. A future Redis or JDBC-backed
 * implementation can be swapped in without touching the core use case.
 */
public interface JobRepository {

    /**
     * Persists or updates a job (keyed by {@code jobId}).
     */
    void save(MigrationJob job);

    /**
     * Returns the job with the given id, or empty if none exists.
     */
    Optional<MigrationJob> findById(String jobId);

    /**
     * Returns all jobs, ordered most-recently-submitted first.
     */
    List<MigrationJob> findAll();
}
