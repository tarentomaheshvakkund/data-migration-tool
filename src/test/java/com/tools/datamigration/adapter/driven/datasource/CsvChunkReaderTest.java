package com.tools.datamigration.adapter.driven.datasource;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.MigrationTemplate;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CsvChunkReaderTest {

    private static ColumnDefinition col(String name) {
        ColumnDefinition c = new ColumnDefinition();
        c.setTargetField(name);
        c.setSourceField(name);
        return c;
    }

    private MigrationTemplate newTemplate(int batchSize, String... headerNames) {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("t");
        t.setBatchSize(batchSize);
        t.setColumns(java.util.Arrays.stream(headerNames).map(CsvChunkReaderTest::col).toList());
        return t;
    }

    private InputStream stream(String csv) {
        return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnAllRowsInOneChunkWhenSmaller() throws Exception {
        MigrationTemplate t = newTemplate(10, "id", "name");
        String csv = "id,name\n1,Alice\n2,Bob\n";
        try (CsvChunkReader reader = new CsvChunkReader(stream(csv), t)) {
            List<Map<String, String>> chunk = reader.nextChunk();
            assertThat(chunk).hasSize(2);
            assertThat(chunk.get(0)).containsEntry("id", "1").containsEntry("name", "Alice");
            assertThat(chunk.get(1)).containsEntry("id", "2").containsEntry("name", "Bob");
            assertThat(reader.getTotalRowsRead()).isEqualTo(2);
            assertThat(reader.nextChunk()).isEmpty();
        }
    }

    @Test
    void shouldRespectBatchSize() throws Exception {
        MigrationTemplate t = newTemplate(2, "id");
        String csv = "id\n1\n2\n3\n4\n";
        try (CsvChunkReader reader = new CsvChunkReader(stream(csv), t)) {
            assertThat(reader.nextChunk()).hasSize(2);
            assertThat(reader.nextChunk()).hasSize(2);
            assertThat(reader.nextChunk()).isEmpty();
            assertThat(reader.getTotalRowsRead()).isEqualTo(4);
        }
    }

    @Test
    void shouldIgnoreUndeclaredCsvColumns() throws Exception {
        MigrationTemplate t = newTemplate(10, "id");
        String csv = "id,name,age\n1,Alice,30\n";
        try (CsvChunkReader reader = new CsvChunkReader(stream(csv), t)) {
            Map<String, String> row = reader.nextChunk().get(0);
            assertThat(row).hasSize(1).containsEntry("id", "1");
        }
    }

    @Test
    void shouldReturnNullForMissingDeclaredHeaders() throws Exception {
        MigrationTemplate t = newTemplate(10, "id", "missing");
        String csv = "id\n1\n";
        try (CsvChunkReader reader = new CsvChunkReader(stream(csv), t)) {
            Map<String, String> row = reader.nextChunk().get(0);
            assertThat(row).containsEntry("id", "1").containsEntry("missing", null);
        }
    }

    @Test
    void shouldSkipEmptyLines() throws Exception {
        MigrationTemplate t = newTemplate(10, "id");
        String csv = "id\n1\n\n2\n";
        try (CsvChunkReader reader = new CsvChunkReader(stream(csv), t)) {
            assertThat(reader.nextChunk()).hasSize(2);
        }
    }

    @Test
    void shouldReturnEmptyListWhenOnlyHeaderPresent() throws Exception {
        MigrationTemplate t = newTemplate(10, "id");
        try (CsvChunkReader reader = new CsvChunkReader(stream("id\n"), t)) {
            assertThat(reader.nextChunk()).isEmpty();
            assertThat(reader.getTotalRowsRead()).isZero();
        }
    }

    @Test
    void shouldMatchHeadersCaseInsensitively() throws Exception {
        MigrationTemplate t = newTemplate(10, "Id");
        try (CsvChunkReader reader = new CsvChunkReader(stream("ID\n42\n"), t)) {
            assertThat(reader.nextChunk().get(0)).containsEntry("Id", "42");
        }
    }
}
