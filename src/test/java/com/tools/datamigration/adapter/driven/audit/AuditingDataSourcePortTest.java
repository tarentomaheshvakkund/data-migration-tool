package com.tools.datamigration.adapter.driven.audit;

import com.tools.datamigration.core.domain.AuditEvent;
import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.port.driven.AuditLogger;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
class AuditingDataSourcePortTest {

    private static final String TEST_JOB_ID = "j";
    private static final String TEST_TABLE  = "t";
    private static final String FIELD_ID    = "id";
    private static final String FIELD_NAME  = "name";

    @Test
    void shouldEmitChunkEventWithFirstPkLastPkSamplesAndChecksum() throws Exception {
        var logger = new CapturingLogger();
        try (var decorator = new AuditingDataSourcePort(
                new StubSource(List.of(
                        row("1", "Alice"), row("2", "Bob"), row("3", "Carol"),
                        row("4", "Dan"), row("5", "Eve"))),
                logger, "job-1", template(false), 3)) {
            decorator.nextChunk();
        }
        assertThat(logger.events).hasSize(1);
        var ev = logger.events.get(0);
        assertThat(ev.event()).isEqualTo(AuditEvent.Type.CHUNK);
        assertThat(ev.jobId()).isEqualTo("job-1");
        assertThat(ev.chunkSeq()).isEqualTo(1);
        assertThat(ev.chunkSize()).isEqualTo(5);
        assertThat(ev.firstPk()).isEqualTo("1");
        assertThat(ev.lastPk()).isEqualTo("5");
        assertThat(ev.pkSamples()).containsExactly("1", "3", "5");
        assertThat(ev.checksum()).hasSize(16);
        assertThat(ev.chunkIntervalMs()).isNotNull().isGreaterThanOrEqualTo(0L);
    }

    @Test
    void shouldJoinCompositePrimaryKeyWithPipeSeparator() throws Exception {
        var r1 = new LinkedHashMap<String, String>();
        r1.put("tenant", "T1"); r1.put(FIELD_ID, "100"); r1.put("v", "x");
        var r2 = new LinkedHashMap<String, String>();
        r2.put("tenant", "T2"); r2.put(FIELD_ID, "200"); r2.put("v", "y");
        var logger = new CapturingLogger();
        try (var decorator = new AuditingDataSourcePort(
                new StubSource(List.of(r1, r2)), logger, "job-2", template(true), 5)) {
            decorator.nextChunk();
        }
        var ev = logger.events.get(0);
        assertThat(ev.firstPk()).isEqualTo("T1|100");
        assertThat(ev.lastPk()).isEqualTo("T2|200");
    }

    @Test
    void shouldProduceStableChecksumForSameInputAndDifferentChecksumWhenPkChanges() throws Exception {
        var rowsA = List.of(row("1", "A"), row("2", "B"), row("3", "C"));
        var rowsB = List.of(row("1", "A"), row("2", "B"), row("4", "C"));
        var logA1 = new CapturingLogger();
        var logA2 = new CapturingLogger();
        var logB  = new CapturingLogger();
        try (var d = new AuditingDataSourcePort(new StubSource(rowsA), logA1, TEST_JOB_ID, template(false), 5)) { d.nextChunk(); }
        try (var d = new AuditingDataSourcePort(new StubSource(rowsA), logA2, TEST_JOB_ID, template(false), 5)) { d.nextChunk(); }
        try (var d = new AuditingDataSourcePort(new StubSource(rowsB), logB,  TEST_JOB_ID, template(false), 5)) { d.nextChunk(); }
        assertThat(logA1.events.get(0).checksum()).isEqualTo(logA2.events.get(0).checksum());
        assertThat(logA1.events.get(0).checksum()).isNotEqualTo(logB.events.get(0).checksum());
    }

    @Test
    void shouldNotEmitAuditEventForEmptyChunk() throws Exception {
        var logger = new CapturingLogger();
        try (var decorator = new AuditingDataSourcePort(
                new StubSource(List.of()), logger, TEST_JOB_ID, template(false), 5)) {
            decorator.nextChunk();
        }
        assertThat(logger.events).isEmpty();
    }

    @Test
    void shouldReturnNullChunkWithoutEmittingAuditEvent() throws Exception {
        var logger = new CapturingLogger();
        List<Map<String, String>> result;
        try (var decorator = new AuditingDataSourcePort(
                new NullReturningSource(), logger, TEST_JOB_ID, template(false), 5)) {
            result = decorator.nextChunk();
        }
        assertThat(result).isNull();
        assertThat(logger.events).isEmpty();
    }

    @Test
    void shouldDelegateTotalRowsReadToUnderlyingSource() throws Exception {
        try (var src = new StubSource(List.of(row("1", "A"), row("2", "B")));
             var decorator = new AuditingDataSourcePort(src, new CapturingLogger(), TEST_JOB_ID, template(false), 2)) {
            decorator.nextChunk();
            assertThat(decorator.getTotalRowsRead()).isEqualTo(src.getTotalRowsRead());
        }
    }

    @Test
    void shouldDelegateCloseToUnderlyingSource() throws IOException {
        var src = new CloseTrackingSource();
        try (src; var decorator = new AuditingDataSourcePort(src, new CapturingLogger(), TEST_JOB_ID, template(false), 2)) {
            assertThat(src.closed).isFalse();
        }
        assertThat(src.closed).isTrue();
    }

    @Test
    void shouldThrowWhenDelegateIsNull() {
        var logger = new CapturingLogger();
        var t = template(false);
        assertThrows(NullPointerException.class,
                () -> new AuditingDataSourcePort(null, logger, TEST_JOB_ID, t, 2));
    }

    @Test
    void shouldThrowWhenAuditLoggerIsNull() {
        try (var src = new StubSource(List.of())) {
            var t = template(false);
            assertThrows(NullPointerException.class,
                    () -> new AuditingDataSourcePort(src, null, TEST_JOB_ID, t, 2));
        }
    }

    @Test
    void shouldThrowWhenJobIdIsNull() {
        try (var src = new StubSource(List.of())) {
            var logger = new CapturingLogger();
            var t = template(false);
            assertThrows(NullPointerException.class,
                    () -> new AuditingDataSourcePort(src, logger, null, t, 2));
        }
    }

    @Test
    void shouldThrowWhenTemplateIsNull() {
        try (var src = new StubSource(List.of())) {
            var logger = new CapturingLogger();
            assertThrows(NullPointerException.class,
                    () -> new AuditingDataSourcePort(src, logger, TEST_JOB_ID, null, 2));
        }
    }

    @Test
    void shouldIncrementChunkSeqAcrossConsecutiveChunks() throws Exception {
        var logger = new CapturingLogger();
        try (var decorator = new AuditingDataSourcePort(
                new MultiChunkSource(
                        List.of(row("1", "A"), row("2", "B")),
                        List.of(row("3", "C"), row("4", "D"))),
                logger, TEST_JOB_ID, template(false), 2)) {
            decorator.nextChunk();
            decorator.nextChunk();
        }
        assertThat(logger.events).hasSize(2);
        assertThat(logger.events.get(0).chunkSeq()).isEqualTo(1);
        assertThat(logger.events.get(1).chunkSeq()).isEqualTo(2);
    }

    @Test
    void shouldCapSamplesToChunkSizeWhenSampleCountExceedsChunkSize() throws Exception {
        var logger = new CapturingLogger();
        try (var decorator = new AuditingDataSourcePort(
                new StubSource(List.of(row("42", "Solo"))), logger, TEST_JOB_ID, template(false), 10)) {
            decorator.nextChunk();
        }
        assertThat(logger.events.get(0).pkSamples()).containsExactly("42");
    }

    @Test
    void shouldReturnEmptySamplesAndNullChecksumWhenNoPrimaryKeysDefined() throws Exception {
        var logger = new CapturingLogger();
        try (var decorator = new AuditingDataSourcePort(
                new StubSource(List.of(row("1", "A"))), logger, TEST_JOB_ID, templateWithNoPk(), 3)) {
            decorator.nextChunk();
        }
        var ev = logger.events.get(0);
        assertThat(ev.pkSamples()).isEmpty();
        assertThat(ev.checksum()).isNull();
        assertThat(ev.firstPk()).isNull();
        assertThat(ev.lastPk()).isNull();
    }

    @Test
    void shouldFallBackToTargetFieldWhenSourceFieldIsNotSet() throws Exception {
        var col = new ColumnDefinition();
        col.setTargetField("user_id");
        col.setPrimaryKey(true);
        col.setType(ColumnType.STRING);
        var t = new MigrationTemplate();
        t.setTableName(TEST_TABLE);
        t.setOperation(Operation.INSERT);
        t.setBatchSize(10);
        t.setColumns(List.of(col));
        var rowData = new LinkedHashMap<String, String>();
        rowData.put("user_id", "99");
        var logger = new CapturingLogger();
        try (var d = new AuditingDataSourcePort(new StubSource(List.of(rowData)), logger, TEST_JOB_ID, t, 2)) {
            d.nextChunk();
        }
        assertThat(logger.events.get(0).firstPk()).isEqualTo("99");
    }

    @Test
    void shouldAccumulateCumulativeRowsAcrossChunks() throws Exception {
        var logger = new CapturingLogger();
        try (var decorator = new AuditingDataSourcePort(
                new MultiChunkSource(
                        List.of(row("1", "A"), row("2", "B")),
                        List.of(row("3", "C"))),
                logger, TEST_JOB_ID, template(false), 2)) {
            decorator.nextChunk();
            decorator.nextChunk();
        }
        assertThat(logger.events.get(0).cumulativeRows()).isEqualTo(2L);
        assertThat(logger.events.get(1).cumulativeRows()).isEqualTo(3L);
    }

    private static Map<String, String> row(String id, String name) {
        var m = new LinkedHashMap<String, String>();
        m.put(FIELD_ID, id);
        m.put(FIELD_NAME, name);
        return m;
    }

    private static MigrationTemplate template(boolean composite) {
        var t = new MigrationTemplate();
        t.setTableName(TEST_TABLE);
        t.setOperation(Operation.INSERT);
        t.setBatchSize(10);
        var cols = new ArrayList<ColumnDefinition>();
        if (composite) {
            cols.add(pk("tenant"));
            cols.add(pk(FIELD_ID));
            cols.add(plain("v"));
        } else {
            cols.add(pk(FIELD_ID));
            cols.add(plain(FIELD_NAME));
        }
        t.setColumns(cols);
        return t;
    }

    private static MigrationTemplate templateWithNoPk() {
        var t = new MigrationTemplate();
        t.setTableName(TEST_TABLE);
        t.setOperation(Operation.INSERT);
        t.setBatchSize(10);
        t.setColumns(List.of(plain(FIELD_ID), plain(FIELD_NAME)));
        return t;
    }

    private static ColumnDefinition pk(String name) {
        var c = new ColumnDefinition();
        c.setSourceField(name);
        c.setTargetField(name);
        c.setType(ColumnType.STRING);
        c.setPrimaryKey(true);
        return c;
    }

    private static ColumnDefinition plain(String name) {
        var c = new ColumnDefinition();
        c.setSourceField(name);
        c.setTargetField(name);
        c.setType(ColumnType.STRING);
        return c;
    }

    private static class StubSource implements DataSourcePort {
        private final List<Map<String, String>> rows;
        private boolean served;

        StubSource(List<Map<String, String>> rows) { this.rows = rows; }

        @Override public List<Map<String, String>> nextChunk() {
            if (served) return List.of();
            served = true;
            return rows;
        }

        @Override public long getTotalRowsRead() { return served ? rows.size() : 0L; }

        @SuppressWarnings("java:S1186")
        @Override public void close() {}
    }

    private static class MultiChunkSource implements DataSourcePort {
        private final List<List<Map<String, String>>> chunks;
        private int index;
        private long previousChunksCount;

        MultiChunkSource(List<Map<String, String>> first, List<Map<String, String>> second) {
            this.chunks = List.of(first, second);
        }

        @Override public List<Map<String, String>> nextChunk() {
            if (index >= chunks.size()) return List.of();
            previousChunksCount = chunks.subList(0, index).stream().mapToLong(List::size).sum();
            return chunks.get(index++);
        }

        @Override public long getTotalRowsRead() { return previousChunksCount; }

        @SuppressWarnings("java:S1186")
        @Override public void close() {}
    }

    private static class NullReturningSource implements DataSourcePort {
        @Override public List<Map<String, String>> nextChunk() { return null; }
        @Override public long getTotalRowsRead() { return 0L; }

        @SuppressWarnings("java:S1186")
        @Override public void close() {}
    }

    private static class CloseTrackingSource implements DataSourcePort {
        boolean closed;
        @Override public List<Map<String, String>> nextChunk() { return List.of(); }
        @Override public long getTotalRowsRead() { return 0L; }
        @Override public void close() throws IOException { closed = true; }
    }

    private static class CapturingLogger implements AuditLogger {
        final List<AuditEvent> events = new ArrayList<>();
        @Override public void log(AuditEvent event) { events.add(event); }
    }
}
