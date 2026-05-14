package com.tools.datamigration.core.domain;

import java.util.Map;
import java.util.Objects;

/**
 * Captures a single row that could not be written to the target during a migration job.
 *
 * <p>Instances are stored by {@link com.tools.datamigration.core.port.driven.FailedRowRepository}
 * per jobId and exposed via the {@code GET /api/migration/errors/{jobId}} endpoint.
 *
 * @param rowIndex     1-based global row number within the source file
 * @param sourceData   raw CSV values keyed by source field (header) name; stored as an
 *                     unmodifiable snapshot to prevent post-construction mutation
 * @param errorMessage human-readable reason the row was rejected; must not be {@code null}
 */
public record FailedRow(long rowIndex, Map<String, String> sourceData, String errorMessage) {

    /**
     * Validates invariants and defensively copies {@code sourceData} so callers cannot
     * mutate recorded state after construction.
     */
    public FailedRow {
        Objects.requireNonNull(errorMessage, "errorMessage must not be null");
        sourceData = (sourceData == null) ? Map.of() : Map.copyOf(sourceData);
    }
}
