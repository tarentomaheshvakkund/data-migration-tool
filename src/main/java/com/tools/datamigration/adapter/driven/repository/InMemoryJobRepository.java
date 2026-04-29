package com.tools.datamigration.adapter.driven.repository;

import com.tools.datamigration.core.domain.MigrationJob;
import com.tools.datamigration.core.port.driven.JobRepository;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe in-memory implementation of {@link JobRepository} backed by a
 * {@link ConcurrentHashMap}.
 *
 * <p>Suitable for a single-instance deployment. Job state is lost on restart —
 * acceptable for the current scope. A persistent implementation (Redis, JDBC)
 * can replace this class without any other changes.
 */
@Repository
public class InMemoryJobRepository implements JobRepository {

    private final ConcurrentMap<String, MigrationJob> jobs = new ConcurrentHashMap<>();

    @Override
    public void save(MigrationJob job) {
        jobs.put(job.getJobId(), job);
    }

    @Override
    public Optional<MigrationJob> findById(String jobId) {
        return Optional.ofNullable(jobs.get(jobId));
    }

    @Override
    public List<MigrationJob> findAll() {
        return jobs.values().stream()
                .sorted(Comparator.comparing(MigrationJob::getSubmittedAt).reversed())
                .toList();
    }
}
