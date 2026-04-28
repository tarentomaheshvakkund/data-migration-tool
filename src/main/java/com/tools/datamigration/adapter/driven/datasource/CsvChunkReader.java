package com.tools.datamigration.adapter.driven.datasource;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.MigrationTemplate;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Streams a CSV file in memory-safe chunks (batches).
 *
 * <p>Each row is returned as a {@code Map<String, String>} keyed by the CSV header
 * name. Only headers declared in the template's column definitions are included;
 * unknown CSV columns are silently ignored.
 *
 * <p>This class is an internal implementation detail of {@link CsvDataSourceAdapter}
 * and is not part of the public API.
 */
@Slf4j
class CsvChunkReader implements Closeable {

    private final CSVParser parser;
    private final Iterator<CSVRecord> iterator;
    private final int chunkSize;
    private final List<String> expectedHeaders;
    private final Map<String, Integer> headerMap;
    private long totalRowsRead;

    CsvChunkReader(InputStream csvStream, MigrationTemplate template) throws IOException {
        this.chunkSize = template.getBatchSize();
        this.expectedHeaders = template.getColumns().stream()
                .map(ColumnDefinition::getCsvHeader)
                .toList();

        Reader reader = new InputStreamReader(csvStream, StandardCharsets.UTF_8);

        this.parser = CSVFormat.DEFAULT
                .builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreHeaderCase(true)
                .setTrim(true)
                .setIgnoreEmptyLines(true)
                .build()
                .parse(reader);

        this.iterator  = parser.iterator();
        this.headerMap = parser.getHeaderMap();
    }

    /**
     * Returns the next batch of rows, or an empty list when the stream is exhausted.
     *
     * @return list of rows as header→value maps; empty list signals end of data
     */
    List<Map<String, String>> nextChunk() {
        List<Map<String, String>> chunk = new ArrayList<>(chunkSize);

        while (iterator.hasNext() && chunk.size() < chunkSize) {
            chunk.add(extractRow(iterator.next()));
            totalRowsRead++;
        }

        if (!chunk.isEmpty()) {
            log.debug("Read chunk — rows={}, totalSoFar={}", chunk.size(), totalRowsRead);
        }
        return chunk;
    }

    long getTotalRowsRead() { return totalRowsRead; }

    @Override
    public void close() throws IOException {
        parser.close();
    }

    /**
     * Extracts only the declared headers from a single CSV record.
     * Missing headers produce a null value; undeclared CSV columns are ignored.
     */
    private Map<String, String> extractRow(CSVRecord csvRecord) {
        Map<String, String> row = LinkedHashMap.newLinkedHashMap(expectedHeaders.size());
        for (String header : expectedHeaders) {
            String value = headerMap.containsKey(header.toLowerCase(Locale.ROOT))
                    ? csvRecord.get(header)
                    : null;
            row.put(header, value);
        }
        return row;
    }
}
