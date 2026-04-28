package com.tools.datamigration.core.port.driven;

import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;

/**
 * Outbound port representing the target into which migration data is written.
 *
 * <p>This abstraction decouples WHERE the data goes (PostgreSQL, MySQL, Oracle,
 * MongoDB, BigQuery, …) from the application core. Adding a new database target
 * only requires implementing this interface — the use case is untouched.
 *
 * <p>Current implementations:
 * <ul>
 *   <li>{@code PostgresDataWriteAdapter} — uses the PostgreSQL COPY protocol for bulk inserts</li>
 *   <li>{@code JdbcDataWriteAdapter} — uses standard JDBC batch updates for any JDBC-compatible DB</li>
 * </ul>
 */
public interface DataWritePort {

    /**
     * Writes all rows from {@code source} into the target described by {@code template}.
     *
     * @param template   validated migration template (table, operation, column mapping)
     * @param source     data source providing rows in chunks
     * @return {@link MigrationResult} with row counts and elapsed time
     * @throws MigrationException on database or I/O failure
     */
    MigrationResult write(MigrationTemplate template, DataSourcePort source)
            throws MigrationException;

    /**
     * Human-readable name for this write target, used in logs and health checks.
     * Example: {@code "PostgreSQL (COPY)"}, {@code "Generic JDBC"}.
     *
     * @return target name string
     */
    String targetName();
}
