package com.tools.datamigration.core.port.driven;

import java.io.Closeable;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Outbound port representing a data source that delivers migration rows in chunks.
 *
 * <p>This abstraction decouples WHERE the data comes from (CSV file, Kafka topic,
 * REST API, S3 object, database cursor) from HOW it is written to the target.
 * Adding a new data source only requires implementing this interface — the core
 * use case and all write adapters remain unchanged.
 *
 * <p>Each row is a {@code Map} keyed by the CSV/source header name mapped to a
 * raw string value. Type conversion is the responsibility of the write adapter.
 *
 * <p>Implementations must be {@link Closeable} to ensure underlying resources
 * (file handles, network connections) are always released.
 */
public interface DataSourcePort extends Closeable {

    /**
     * Returns the next batch of rows, or an empty list when the source is exhausted.
     *
     * @return list of rows; empty list signals end of data
     * @throws IOException on I/O failure reading from the underlying source
     */
    List<Map<String, String>> nextChunk() throws IOException;

    /**
     * Total number of rows consumed from this source so far across all chunks.
     *
     * @return cumulative row count
     */
    long getTotalRowsRead();
}
