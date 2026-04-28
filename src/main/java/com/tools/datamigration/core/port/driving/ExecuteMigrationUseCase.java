package com.tools.datamigration.core.port.driving;

import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.port.driven.DataSourcePort;

/**
 * Inbound port — the primary use case this application exposes.
 *
 * <p>Inbound adapters (REST controller, Kafka consumer, CLI, S3 trigger, etc.)
 * call this interface to execute a migration job. The adapter is responsible for:
 * <ol>
 *   <li>Parsing the migration template (via {@link com.tools.datamigration.core.port.driven.TemplateParserPort})</li>
 *   <li>Creating the appropriate {@link DataSourcePort} for its technology (CSV, Kafka, API, …)</li>
 *   <li>Calling {@link #execute} and returning the result to its caller</li>
 * </ol>
 *
 * <p>This design means adding a new trigger mechanism (e.g. Kafka) only requires
 * a new inbound adapter — the core logic is untouched.
 */
public interface ExecuteMigrationUseCase {

    /**
     * Executes a full migration job.
     *
     * @param template   validated migration template describing target table and columns
     * @param dataSource source adapter providing rows in chunks
     * @return {@link MigrationResult} with row counts and timing
     * @throws MigrationException on database or I/O failure
     */
    MigrationResult execute(MigrationTemplate template, DataSourcePort dataSource)
            throws MigrationException;
}
