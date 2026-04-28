package com.tools.datamigration.adapter.driven.datasource;

import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.port.driven.DataSourcePort;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

/**
 * Outbound adapter that implements {@link DataSourcePort} by reading rows
 * from a CSV file in memory-safe chunks.
 *
 * <p>This is the CSV-specific adapter. Future data source adapters for Kafka topics,
 * S3 objects, database cursors, or REST API responses would each implement
 * {@link DataSourcePort} without changing the application core at all.
 *
 * <p>Usage by an inbound adapter:
 * <pre>{@code
 * try (CsvDataSourceAdapter source = new CsvDataSourceAdapter(inputStream, template)) {
 *     migrationUseCase.execute(template, source);
 * }
 * }</pre>
 */
public class CsvDataSourceAdapter implements DataSourcePort {

    private final CsvChunkReader reader;

    /**
     * Creates a CSV-backed source adapter.
     *
     * @param inputStream raw bytes of the CSV file
     * @param template    migration template providing batch size and expected headers
     * @throws IOException if the CSV header row cannot be read
     */
    public CsvDataSourceAdapter(InputStream inputStream, MigrationTemplate template)
            throws IOException {
        this.reader = new CsvChunkReader(inputStream, template);
    }

    @Override
    public List<Map<String, String>> nextChunk() throws IOException {
        return reader.nextChunk();
    }

    @Override
    public long getTotalRowsRead() {
        return reader.getTotalRowsRead();
    }

    @Override
    public void close() throws IOException {
        reader.close();
    }
}
