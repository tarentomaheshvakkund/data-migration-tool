package com.tools.datamigration.core.usecase;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.DataWritePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationServiceTest {

    @Mock
    private DataWritePort dataWritePort;

    @Mock
    private DataSourcePort dataSource;

    private MigrationService service;

    @BeforeEach
    void setUp() {
        lenient().when(dataWritePort.targetName()).thenReturn("Test DB");
        service = new MigrationService(dataWritePort);
    }

    @Test
    void shouldDelegateToWritePortWithValidTemplate() throws MigrationException {
        MigrationTemplate template = insertTemplate();
        MigrationResult expected = MigrationResult.of("users", "INSERT", 100, 100, 0, 0, 50);
        when(dataWritePort.write(any(MigrationTemplate.class), any(DataSourcePort.class)))
                .thenReturn(expected);

        MigrationResult result = service.execute(template, dataSource);

        assertEquals("users", result.tableName());
        assertEquals(100L, result.rowsInserted());
        verify(dataWritePort).write(template, dataSource);
    }

    @Test
    void shouldThrowWhenTemplateHasNoTableName() {
        MigrationTemplate template = new MigrationTemplate();
        template.setColumns(List.of(column("id", ColumnType.UUID, true)));

        assertThrows(IllegalArgumentException.class, () -> service.execute(template, dataSource));
        verifyNoInteractions(dataSource);
    }

    @Test
    void shouldThrowWhenTemplateHasNoColumns() {
        MigrationTemplate template = new MigrationTemplate();
        template.setTableName("users");

        assertThrows(IllegalArgumentException.class, () -> service.execute(template, dataSource));
        verifyNoInteractions(dataSource);
    }

    @Test
    void shouldThrowWhenUpsertHasNoPrimaryKey() {
        MigrationTemplate template = new MigrationTemplate();
        template.setTableName("users");
        template.setOperation(Operation.UPSERT);
        template.setColumns(List.of(column("name", ColumnType.STRING, false)));

        assertThrows(IllegalArgumentException.class, () -> service.execute(template, dataSource));
        verifyNoInteractions(dataWritePort);
    }

    @Test
    void shouldThrowWhenUpdateHasNoPrimaryKey() {
        MigrationTemplate template = new MigrationTemplate();
        template.setTableName("users");
        template.setOperation(Operation.UPDATE);
        template.setColumns(List.of(column("name", ColumnType.STRING, false)));

        assertThrows(IllegalArgumentException.class, () -> service.execute(template, dataSource));
        verifyNoInteractions(dataWritePort);
    }

    @Test
    void shouldPropagateWritePortException() throws MigrationException {
        MigrationTemplate template = insertTemplate();
        when(dataWritePort.write(any(), any())).thenThrow(new MigrationException("DB write error"));

        assertThrows(MigrationException.class, () -> service.execute(template, dataSource));
    }

    @Test
    void shouldReturnResultFromWritePort() throws MigrationException {
        MigrationTemplate template = upsertTemplate();
        MigrationResult expected = MigrationResult.of("users", "UPSERT", 50, 30, 20, 0, 100);
        when(dataWritePort.write(any(), any())).thenReturn(expected);

        MigrationResult result = service.execute(template, dataSource);

        assertEquals(30L, result.rowsInserted());
        assertEquals(20L, result.rowsUpdated());
    }

    private MigrationTemplate insertTemplate() {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("users");
        t.setOperation(Operation.INSERT);
        t.setBatchSize(500);
        t.setColumns(List.of(
                column("id", ColumnType.UUID, true),
                column("name", ColumnType.STRING, false)));
        return t;
    }

    private MigrationTemplate upsertTemplate() {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("users");
        t.setOperation(Operation.UPSERT);
        t.setBatchSize(500);
        t.setColumns(List.of(
                column("id", ColumnType.UUID, true),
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
