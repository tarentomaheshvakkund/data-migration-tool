package com.tools.datamigration.core.usecase;

import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.ExportSourceType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.port.driven.TableReaderPort;
import com.tools.datamigration.core.port.driving.ExportTableUseCase;
import com.tools.datamigration.core.util.Constants;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * Core use case that routes an export request to the matching {@link TableReaderPort}
 * and streams CSV output to the caller.
 */
@Slf4j
public class ExportService implements ExportTableUseCase {

    private final List<TableReaderPort> readers;

    public ExportService(List<TableReaderPort> readers) {
        this.readers = readers;
    }

    @Override
    public void export(ExportRequest request, OutputStream out) throws MigrationException {
        validate(request);

        TableReaderPort reader = readers.stream()
                .filter(r -> r.sourceType() == request.getSourceType())
                .findFirst()
                .orElseThrow(() -> new MigrationException(
                        Constants.EXPORT_NO_ADAPTER.formatted(request.getSourceType())));

        log.info("Export starting — source={}, table={}", request.getSourceType(), request.getTableName());
        long startMs = System.currentTimeMillis();

        try {
            reader.exportToCsv(request, out);
        } catch (IOException e) {
            throw new MigrationException(
                    Constants.EXPORT_FAILED.formatted(request.getTableName(), e.getMessage()), e);
        }

        log.info("Export complete — table={}, elapsed={}ms",
                request.getTableName(), System.currentTimeMillis() - startMs);
    }

    private void validate(ExportRequest request) {
        if (request.getTableName() == null || request.getTableName().isBlank()) {
            throw new IllegalArgumentException(Constants.TABLE_NAME_REQUIRED);
        }
        if (request.getSourceType() == null) {
            throw new IllegalArgumentException(Constants.EXPORT_SOURCE_TYPE_REQUIRED);
        }
        if (request.getSourceType() == ExportSourceType.CASSANDRA
                && request.getCassandra() == null) {
            throw new IllegalArgumentException(Constants.EXPORT_CASSANDRA_CONFIG_REQUIRED);
        }
    }
}
