package com.tools.datamigration.core.port.driven;

import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.ExportSourceType;
import com.tools.datamigration.core.domain.MigrationException;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Driven port for reading all rows from a database table and writing them
 * as CSV to the provided {@link OutputStream}.
 *
 * <p>Implementations stream data directly to {@code out} without buffering
 * the entire result set in memory, enabling exports of millions of rows.
 */
public interface TableReaderPort {

    /** The source database type this adapter handles. */
    ExportSourceType sourceType();

    /**
     * Exports the full table (or selected columns) described by {@code request}
     * as CSV (with header row) to {@code out}.
     *
     * @param request export configuration — table name, columns, connection details
     * @param out     destination stream; caller is responsible for closing it
     * @throws IOException        on I/O failure writing to {@code out}
     * @throws MigrationException on database read failure
     */
    void exportToCsv(ExportRequest request, OutputStream out)
            throws IOException, MigrationException;
}
