package com.tools.datamigration.core.port.driving;

import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.MigrationException;

import java.io.OutputStream;

/**
 * Driving port for the table-export use case.
 *
 * <p>Implementations select the correct {@link com.tools.datamigration.core.port.driven.TableReaderPort}
 * for the requested source type and stream CSV rows to {@code out}.
 */
public interface ExportTableUseCase {

    /**
     * Exports the table described by {@code request} as CSV to {@code out}.
     *
     * @param request export configuration parsed from the YAML template
     * @param out     destination output stream (HTTP response body, file, etc.)
     * @throws MigrationException on read or serialization failure
     */
    void export(ExportRequest request, OutputStream out) throws MigrationException;
}
