package com.tools.datamigration.core.port.driving;

import com.tools.datamigration.core.domain.MigrationJob;
import com.tools.datamigration.core.domain.MigrationTemplate;

import java.io.IOException;

/**
 * Inbound port for non-blocking ("fire-and-poll") migration submission.
 *
 * <p>Implementations save the uploaded data to a temp file, register a
 * {@link MigrationJob} in the {@link com.tools.datamigration.core.port.driven.JobRepository},
 * dispatch execution to a background thread pool, and return immediately.
 * Callers then poll the status endpoint with the returned {@code jobId}.
 */
public interface SubmitMigrationUseCase {

    /**
     * Submits a CSV-source migration job for asynchronous execution.
     *
     * @param template     parsed migration template (already validated by caller)
     * @param csvBytes     raw bytes of the uploaded CSV file
     * @param templateName original template filename (informational)
     * @return the registered {@link MigrationJob} in PENDING state with a generated jobId
     * @throws IOException if the temp file cannot be written
     */
    MigrationJob submit(MigrationTemplate template, byte[] csvBytes, String templateName)
            throws IOException;
}
