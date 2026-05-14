package com.tools.datamigration.adapter.driven.database;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.FailedRowRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyIn;
import org.postgresql.copy.CopyManager;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostgresDataWriteAdapterTest {

    @Mock private DataSource        dataSource;
    @Mock private Connection        connection;
    @Mock private PGConnection      pgConnection;
    @Mock private CopyManager       copyManager;
    @Mock private CopyIn            copyIn;
    @Mock private Statement         statement;
    @Mock private PreparedStatement preparedStatement;
    @Mock private DataSourcePort    source;
    @Mock private FailedRowRepository failedRowRepository;

    private PostgresDataWriteAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new PostgresDataWriteAdapter(dataSource, failedRowRepository);
    }

    @Test
    void shouldReturnTargetName() {
        assertEquals("PostgreSQL (COPY)", adapter.targetName());
    }

    @Test
    void shouldExecuteDirectInsertSuccessfully() throws Exception {
        MigrationTemplate template = insertTemplate();
        List<Map<String, String>> batch = List.of(Map.of("id", "abc123", "name", "Alice"));

        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(source.getTotalRowsRead()).thenReturn(1L);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);
        when(copyManager.copyIn(anyString())).thenReturn(copyIn);
        when(copyIn.endCopy()).thenReturn(1L);

        MigrationResult result = adapter.write(template, source);

        assertNotNull(result);
        assertEquals("users",  result.tableName());
        assertEquals("INSERT", result.operation());
        assertEquals(1L, result.totalRowsRead());
        assertEquals(1L, result.rowsInserted());
        assertEquals(0L, result.rowsUpdated());
        verify(connection).setAutoCommit(false);
        verify(connection).commit();
        verify(copyIn).writeToCopy(any(byte[].class), eq(0), anyInt());
        verify(copyIn).endCopy();
    }

    @Test
    void shouldHandleEmptySourceForInsertGracefully() throws Exception {
        MigrationTemplate template = insertTemplate();
        when(source.nextChunk()).thenReturn(Collections.emptyList());
        when(source.getTotalRowsRead()).thenReturn(0L);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);

        MigrationResult result = adapter.write(template, source);

        assertNotNull(result);
        assertEquals(0L, result.totalRowsRead());
        assertEquals(0L, result.rowsInserted());
        verify(connection).setAutoCommit(false);
        verify(connection).commit();
        verify(copyManager, never()).copyIn(anyString());
    }

    @Test
    void shouldRollbackWhenCopyInThrowsDuringInsert() throws Exception {
        MigrationTemplate template = insertTemplate();
        List<Map<String, String>> batch = List.of(Map.of("id", "abc123", "name", "Alice"));
        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);
        when(copyManager.copyIn(anyString())).thenThrow(new SQLException("COPY open failed"));

        assertThrows(MigrationException.class, () -> adapter.write(template, source));

        verify(connection).rollback();
        verify(connection, never()).commit();
    }

    @Test
    void shouldCancelCopyStreamAndRollbackWhenWriteThrows() throws Exception {
        MigrationTemplate template = insertTemplate();
        List<Map<String, String>> batch = List.of(Map.of("id", "abc123", "name", "Alice"));
        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);
        when(copyManager.copyIn(anyString())).thenReturn(copyIn);
        when(copyIn.isActive()).thenReturn(true);
        doThrow(new SQLException("write error")).when(copyIn)
                .writeToCopy(any(byte[].class), anyInt(), anyInt());

        assertThrows(MigrationException.class, () -> adapter.write(template, source));

        verify(copyIn).cancelCopy();
        verify(connection).rollback();
    }

    @Test
    void shouldWrapSqlExceptionWhenConnectionFailsForInsert() throws Exception {
        MigrationTemplate template = insertTemplate();
        when(dataSource.getConnection()).thenThrow(new SQLException("connection refused"));

        MigrationException ex = assertThrows(MigrationException.class,
                () -> adapter.write(template, source));
        assertTrue(ex.getMessage().contains("Direct COPY failed"));
    }

    @Test
    void shouldWrapIoExceptionFromSourceDuringInsert() throws Exception {
        MigrationTemplate template = insertTemplate();
        when(source.nextChunk()).thenThrow(new IOException("stream broken"));
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);

        MigrationException ex = assertThrows(MigrationException.class,
                () -> adapter.write(template, source));
        assertTrue(ex.getMessage().contains("COPY protocol error"));
    }

    @Test
    void shouldExecuteUpsertViaStagedOperation() throws Exception {
        MigrationTemplate template = upsertTemplate();
        List<Map<String, String>> batch = List.of(Map.of("id", "abc123", "name", "Bob"));
        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(source.getTotalRowsRead()).thenReturn(1L);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);
        when(copyManager.copyIn(anyString())).thenReturn(copyIn);
        when(copyIn.endCopy()).thenReturn(1L);
        when(connection.prepareStatement(anyString())).thenReturn(preparedStatement);
        when(preparedStatement.executeUpdate()).thenReturn(1);

        MigrationResult result = adapter.write(template, source);

        assertNotNull(result);
        assertEquals("users",  result.tableName());
        assertEquals("UPSERT", result.operation());
        assertEquals(1L, result.rowsInserted());
        assertEquals(0L, result.rowsUpdated());
        verify(connection).setAutoCommit(false);
        verify(connection).commit();
        verify(statement, atLeastOnce()).execute(anyString());
    }

    @Test
    void shouldRollbackAndDropTempTableWhenUpsertMergeFails() throws Exception {
        MigrationTemplate template = upsertTemplate();
        List<Map<String, String>> batch = List.of(Map.of("id", "abc123", "name", "Bob"));
        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);
        when(copyManager.copyIn(anyString())).thenReturn(copyIn);
        when(copyIn.endCopy()).thenReturn(1L);
        when(connection.prepareStatement(anyString())).thenThrow(new SQLException("merge failed"));

        assertThrows(MigrationException.class, () -> adapter.write(template, source));

        verify(connection).rollback();
        verify(connection, never()).commit();
        verify(statement, atLeastOnce()).execute(contains("DROP TABLE"));
    }

    @Test
    void shouldWrapSqlExceptionWhenConnectionFailsForUpsert() throws Exception {
        MigrationTemplate template = upsertTemplate();
        when(dataSource.getConnection()).thenThrow(new SQLException("connection refused"));

        MigrationException ex = assertThrows(MigrationException.class,
                () -> adapter.write(template, source));
        assertTrue(ex.getMessage().contains("Staged operation failed"));
    }

    @Test
    void shouldExecuteUpdateViaStagedOperation() throws Exception {
        MigrationTemplate template = updateTemplate();
        List<Map<String, String>> batch = List.of(Map.of("id", "abc123", "name", "Charlie"));
        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(source.getTotalRowsRead()).thenReturn(1L);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);
        when(copyManager.copyIn(anyString())).thenReturn(copyIn);
        when(copyIn.endCopy()).thenReturn(1L);
        when(connection.prepareStatement(anyString())).thenReturn(preparedStatement);
        when(preparedStatement.executeUpdate()).thenReturn(1);

        MigrationResult result = adapter.write(template, source);

        assertNotNull(result);
        assertEquals("users",  result.tableName());
        assertEquals("UPDATE", result.operation());
        assertEquals(0L, result.rowsInserted());
        assertEquals(1L, result.rowsUpdated());
        verify(connection).setAutoCommit(false);
        verify(connection).commit();
    }

    @Test
    void shouldProcessMultipleRowsInSingleBatch() throws Exception {
        MigrationTemplate template = insertTemplate();
        List<Map<String, String>> batch = List.of(
                Map.of("id", "aaa", "name", "Alice"),
                Map.of("id", "bbb", "name", "Bob"),
                Map.of("id", "ccc", "name", "Carol"));
        when(source.nextChunk()).thenReturn(batch).thenReturn(Collections.emptyList());
        when(source.getTotalRowsRead()).thenReturn(3L);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);
        when(copyManager.copyIn(anyString())).thenReturn(copyIn);
        when(copyIn.endCopy()).thenReturn(3L);

        MigrationResult result = adapter.write(template, source);

        assertEquals(3L, result.totalRowsRead());
        assertEquals(3L, result.rowsInserted());
    }

    @Test
    void shouldRecordElapsedTimeInResult() throws Exception {
        MigrationTemplate template = insertTemplate();
        when(source.nextChunk()).thenReturn(Collections.emptyList());
        when(source.getTotalRowsRead()).thenReturn(0L);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
        when(pgConnection.getCopyAPI()).thenReturn(copyManager);

        MigrationResult result = adapter.write(template, source);

        assertTrue(result.elapsedMillis() >= 0);
        assertNotNull(result.elapsedTime());
    }

    private MigrationTemplate insertTemplate() {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("users");
        t.setOperation(Operation.INSERT);
        t.setBatchSize(500);
        t.setColumns(List.of(
                column("id",   ColumnType.UUID,   true),
                column("name", ColumnType.STRING, false)));
        return t;
    }

    private MigrationTemplate upsertTemplate() {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("users");
        t.setOperation(Operation.UPSERT);
        t.setBatchSize(500);
        t.setColumns(List.of(
                column("id",   ColumnType.UUID,   true),
                column("name", ColumnType.STRING, false)));
        return t;
    }

    private MigrationTemplate updateTemplate() {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("users");
        t.setOperation(Operation.UPDATE);
        t.setBatchSize(500);
        t.setColumns(List.of(
                column("id",   ColumnType.UUID,   true),
                column("name", ColumnType.STRING, false)));
        return t;
    }

    private ColumnDefinition column(String name, ColumnType type, boolean pk) {
        ColumnDefinition col = new ColumnDefinition();
        col.setTargetField(name);
        col.setType(type);
        col.setPrimaryKey(pk);
        col.setNullable(!pk);
        return col;
    }
}
