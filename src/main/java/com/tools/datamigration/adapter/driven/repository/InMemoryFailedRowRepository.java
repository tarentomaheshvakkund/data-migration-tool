package com.tools.datamigration.adapter.driven.repository;

import com.tools.datamigration.core.domain.FailedRow;
import com.tools.datamigration.core.port.driven.FailedRowRepository;
import com.tools.datamigration.core.util.Constants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe in-memory implementation of {@link FailedRowRepository} backed by a
 * {@link ConcurrentHashMap} of synchronised {@link ArrayList}s.
 *
 * <p>Each jobId is bounded to {@link #maxBufferSize} rows to prevent a bad input file
 * from exhausting heap. Rows received after the limit is reached are silently discarded —
 * the caller is responsible for incrementing the {@code rowsFailed} count independently.
 *
 * <p>State is lost on application restart — sufficient for the current single-instance
 * deployment model. A Redis or JDBC backed implementation can replace this class without
 * any other changes.
 */
@Repository
public class InMemoryFailedRowRepository implements FailedRowRepository {

    private final ConcurrentMap<String, List<FailedRow>> store = new ConcurrentHashMap<>();
    private final int maxBufferSize;

    /**
     * @param maxBufferSize maximum failed rows kept per job; controlled by
     *                      {@code migration.failed-row-buffer} (default 10 000).
     *                      Must be a positive integer.
     * @throws IllegalArgumentException if {@code maxBufferSize} is not positive
     */
    public InMemoryFailedRowRepository(
            @Value(Constants.PROP_FAILED_ROW_BUFFER) int maxBufferSize) {
        if (maxBufferSize <= 0) {
            throw new IllegalArgumentException(
                    "maxBufferSize must be positive, got: " + maxBufferSize);
        }
        this.maxBufferSize = maxBufferSize;
    }

    /** {@inheritDoc} */
    @Override
    public void add(String jobId, FailedRow row) {
        Objects.requireNonNull(jobId, "jobId must not be null");
        Objects.requireNonNull(row, "row must not be null");
        List<FailedRow> list = store.computeIfAbsent(
                jobId, k -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (list) {
            if (list.size() < maxBufferSize) {
                list.add(row);
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    public List<FailedRow> findAll(String jobId) {
        List<FailedRow> list = store.get(jobId);
        if (list == null) return List.of();
        synchronized (list) {
            return List.copyOf(list);
        }
    }

    /** {@inheritDoc} */
    @Override
    public long count(String jobId) {
        List<FailedRow> list = store.get(jobId);
        if (list == null) return 0;
        synchronized (list) {
            return list.size();
        }
    }

    /** {@inheritDoc} */
    @Override
    public void clear(String jobId) {
        store.remove(jobId);
    }
}
