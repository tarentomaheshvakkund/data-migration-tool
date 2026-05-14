package com.tools.datamigration.adapter.driven.cassandra;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.DriverTimeoutException;
import com.datastax.oss.driver.api.core.cql.AsyncResultSet;
import com.datastax.oss.driver.api.core.cql.BoundStatement;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.core.domain.CassandraConfig;
import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.FailedRowRepository;
import com.tools.datamigration.core.util.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CassandraDataWriteAdapterTest {

    private static final String INSERT_CQL = "INSERT INTO sunbird.widget (id, name) VALUES (?, ?)";
    private static final String UPDATE_CQL = "UPDATE sunbird.widget SET name = ? WHERE id = ?";

    @Mock private CqlSession        session;
    @Mock private PreparedStatement prepared;
    @Mock private BoundStatement    bound;
    @Mock private AsyncResultSet    asyncResultSet;
    @Mock private DataSourcePort    source;
    @Mock private FailedRowRepository failedRowRepository;

    private CassandraDataWriteAdapter adapter;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        adapter = new CassandraDataWriteAdapter(10, 30, mapper, failedRowRepository) {
            @Override
            protected CqlSession buildSession(CassandraConfig config) {
                return session;
            }
        };
    }

    @Test
    void shouldReturnTargetName() {
        assertEquals(Constants.CASSANDRA_ADAPTER_NAME, adapter.targetName());
    }

    @Test
    void shouldWriteInsertBatchAndReturnCorrectResult() throws Exception {
        MigrationTemplate template = insertTemplate();
        List<Map<String, String>> batch = List.of(
                Map.of("id", UUID.randomUUID().toString(), "name", "Alice"));

        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(session.prepare(anyString())).thenReturn(prepared);
        when(prepared.bind(any(Object[].class))).thenReturn(bound);
        when(session.executeAsync(any(BoundStatement.class)))
                .thenReturn(CompletableFuture.completedFuture(asyncResultSet));

        MigrationResult result = adapter.write(template, source);

        assertNotNull(result);
        assertEquals("sunbird.widget", result.tableName());
        assertEquals("INSERT",          result.operation());
        assertEquals(1L,                result.totalRowsRead());
        assertEquals(1L,                result.rowsInserted());
        assertEquals(0L,                result.rowsUpdated());
        assertEquals(0L,                result.rowsFailed());
        verify(session).prepare(INSERT_CQL);
    }

    @Test
    void shouldWriteUpsertUsingInsertCql() throws Exception {
        MigrationTemplate template = templateWithOperation(Operation.UPSERT);
        List<Map<String, String>> batch = List.of(
                Map.of("id", UUID.randomUUID().toString(), "name", "Bob"));

        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(session.prepare(anyString())).thenReturn(prepared);
        when(prepared.bind(any(Object[].class))).thenReturn(bound);
        when(session.executeAsync(any(BoundStatement.class)))
                .thenReturn(CompletableFuture.completedFuture(asyncResultSet));

        MigrationResult result = adapter.write(template, source);

        assertEquals("UPSERT", result.operation());
        assertEquals(1L,       result.rowsInserted());
        assertEquals(0L,       result.rowsUpdated());
        verify(session).prepare(INSERT_CQL);
    }

    @Test
    void shouldWriteUpdateAndPopulateRowsUpdated() throws Exception {
        MigrationTemplate template = templateWithOperation(Operation.UPDATE);
        List<Map<String, String>> batch = List.of(
                Map.of("id", UUID.randomUUID().toString(), "name", "Charlie"));

        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(session.prepare(anyString())).thenReturn(prepared);
        when(prepared.bind(any(Object[].class))).thenReturn(bound);
        when(session.executeAsync(any(BoundStatement.class)))
                .thenReturn(CompletableFuture.completedFuture(asyncResultSet));

        MigrationResult result = adapter.write(template, source);

        assertEquals("UPDATE", result.operation());
        assertEquals(0L,       result.rowsInserted());
        assertEquals(1L,       result.rowsUpdated());
        verify(session).prepare(UPDATE_CQL);
    }


    @Test
    void shouldGenerateInsertCqlMatchingExpectedFormat() throws Exception {
        when(source.nextChunk()).thenReturn(Collections.emptyList());
        when(session.prepare(anyString())).thenReturn(prepared);

        adapter.write(insertTemplate(), source);

        verify(session).prepare(INSERT_CQL);
    }

    @Test
    void shouldGenerateUpdateCqlWithSetAndWhereClause() throws Exception {
        when(source.nextChunk()).thenReturn(Collections.emptyList());
        when(session.prepare(anyString())).thenReturn(prepared);

        adapter.write(templateWithOperation(Operation.UPDATE), source);

        verify(session).prepare(UPDATE_CQL);
    }

    @Test
    void shouldWrapIoExceptionFromSourceAsMigrationException() throws Exception {
        when(session.prepare(anyString())).thenReturn(prepared);
        when(source.nextChunk()).thenThrow(new IOException("stream broken"));
        MigrationTemplate template = insertTemplate();

        MigrationException ex = assertThrows(MigrationException.class,
                () -> adapter.write(template, source));
        assertTrue(ex.getMessage().contains("sunbird.widget"));
    }

    @Test
    void shouldWrapDriverExceptionAsMigrationException() {
        when(session.prepare(anyString())).thenThrow(new DriverTimeoutException("simulated driver error"));
        MigrationTemplate template = insertTemplate();

        assertThrows(MigrationException.class,
                () -> adapter.write(template, source));
    }

    @Test
    void shouldReturnNullForNullRawValue() {
        assertNull(adapter.convertValue(null, col("x", ColumnType.STRING, false)));
    }

    @Test
    void shouldReturnNullForBlankRawValue() {
        assertNull(adapter.convertValue("   ", col("x", ColumnType.STRING, false)));
    }

    @Test
    void shouldConvertUuidColumn() {
        UUID id = UUID.randomUUID();
        assertEquals(id, adapter.convertValue(id.toString(), col("id", ColumnType.UUID, true)));
    }

    @Test
    void shouldConvertIntegerColumn() {
        assertEquals(42, adapter.convertValue("42", col("age", ColumnType.INTEGER, false)));
    }

    @Test
    void shouldConvertLongColumn() {
        assertEquals(9_999_999_999L,
                adapter.convertValue("9999999999", col("ts", ColumnType.LONG, false)));
    }

    @Test
    void shouldConvertDoubleColumn() {
        assertEquals(3.14, (double) adapter.convertValue("3.14", col("score", ColumnType.DOUBLE, false)),
                0.001);
    }

    @Test
    void shouldConvertStringColumnAsPassThrough() {
        assertEquals("hello", adapter.convertValue("hello", col("name", ColumnType.STRING, false)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "TRUE", "1", "yes", "YES"})
    void shouldConvertBooleanTrueForTrueOneAndYes(String trueVal) {
        assertTrue((Boolean) adapter.convertValue(trueVal, col("active", ColumnType.BOOLEAN, false)),
                "Expected true for input: " + trueVal);
    }

    @Test
    void shouldConvertBooleanFalseForUnrecognizedValue() {
        assertFalse((Boolean) adapter.convertValue("no", col("active", ColumnType.BOOLEAN, false)));
    }

    @Test
    void shouldParseIsoInstantTimestamp() {
        String iso = "2024-01-15T10:30:00Z";
        assertEquals(Instant.parse(iso),
                adapter.convertValue(iso, col("created_at", ColumnType.TIMESTAMP, false)));
    }

    @Test
    void shouldParseLocalDateTimeAsUtcInstant() {
        assertInstanceOf(Instant.class,
                adapter.convertValue("2024-01-15T10:30:00",
                        col("created_at", ColumnType.TIMESTAMP, false)));
    }

    @Test
    void shouldParseEpochMillisAsInstant() {
        long millis = 1_700_000_000_000L;
        assertEquals(Instant.ofEpochMilli(millis),
                adapter.convertValue(String.valueOf(millis),
                        col("created_at", ColumnType.TIMESTAMP, false)));
    }

    @Test
    void shouldThrowIllegalArgumentForUnparsableTimestamp() {
        ColumnDefinition col = col("created_at", ColumnType.TIMESTAMP, false);
        assertThrows(IllegalArgumentException.class,
                () -> adapter.convertValue("not-a-date", col));
    }

    @Test
    void shouldParseDateColumn() {
        assertEquals(LocalDate.of(2000, 6, 15),
                adapter.convertValue("2000-06-15", col("dob", ColumnType.DATE, false)));
    }

    @Test
    void shouldDeserializeJsonStringList() {
        assertEquals(List.of("a", "b"),
                adapter.convertValue("[\"a\",\"b\"]", col("tags", ColumnType.LIST, false)));
    }

    @Test
    void shouldDeserializeJsonStringSet() {
        assertInstanceOf(Set.class,
                adapter.convertValue("[\"admin\",\"user\"]", col("roles", ColumnType.SET, false)));
    }

    @Test
    void shouldThrowIllegalArgumentForInvalidJsonList() {
        ColumnDefinition col = col("tags", ColumnType.LIST, false);
        assertThrows(IllegalArgumentException.class,
                () -> adapter.convertValue("not-json", col));
    }

    private MigrationTemplate insertTemplate() {
        return templateWithOperation(Operation.INSERT);
    }

    private MigrationTemplate templateWithOperation(Operation op) {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("widget");
        t.setOperation(op);
        t.setColumns(List.of(col("id", ColumnType.UUID, true), col("name", ColumnType.STRING, false)));
        t.setCassandra(cassandraConfig());
        t.setBatchSize(100);
        return t;
    }

    private ColumnDefinition col(String name, ColumnType type, boolean pk) {
        ColumnDefinition c = new ColumnDefinition();
        c.setSourceField(name);
        c.setTargetField(name);
        c.setType(type);
        c.setPrimaryKey(pk);
        return c;
    }

    private CassandraConfig cassandraConfig() {
        CassandraConfig cfg = new CassandraConfig();
        cfg.setContactPoints(List.of("localhost:9042"));
        cfg.setKeyspace("sunbird");
        return cfg;
    }
}
