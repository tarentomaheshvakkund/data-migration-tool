package com.tools.datamigration.core.usecase;

import com.tools.datamigration.core.domain.CassandraConfig;
import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.ExportSourceType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.port.driven.TableReaderPort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExportServiceTest {

    private static final String TABLE = "records";

    @Mock private TableReaderPort postgresReader;
    @Mock private TableReaderPort cassandraReader;

    private ExportRequest newPostgresRequest() {
        ExportRequest r = new ExportRequest();
        r.setTableName(TABLE);
        r.setSourceType(ExportSourceType.POSTGRESQL);
        return r;
    }

    private ExportRequest newCassandraRequest() {
        ExportRequest r = new ExportRequest();
        r.setTableName(TABLE);
        r.setSourceType(ExportSourceType.CASSANDRA);
        CassandraConfig cfg = new CassandraConfig();
        cfg.setContactPoints(List.of("localhost:9042"));
        cfg.setKeyspace("ks");
        r.setCassandra(cfg);
        return r;
    }

    @Test
    void shouldDelegateToMatchingReader() throws Exception {
        when(postgresReader.sourceType()).thenReturn(ExportSourceType.POSTGRESQL);
        ExportService service = new ExportService(List.of(postgresReader));
        ExportRequest request = newPostgresRequest();
        OutputStream out = new ByteArrayOutputStream();

        service.export(request, out);

        verify(postgresReader).exportToCsv(request, out);
    }

    @Test
    void shouldThrowWhenNoReaderMatches() {
        when(cassandraReader.sourceType()).thenReturn(ExportSourceType.CASSANDRA);
        ExportService service = new ExportService(List.of(cassandraReader));
        ExportRequest request = newPostgresRequest();
        OutputStream out = new ByteArrayOutputStream();

        assertThatThrownBy(() -> service.export(request, out))
                .isInstanceOf(MigrationException.class)
                .hasMessageContaining("POSTGRESQL");
    }

    @Test
    void shouldWrapReaderIOExceptionAsMigrationException() throws Exception {
        when(postgresReader.sourceType()).thenReturn(ExportSourceType.POSTGRESQL);
        IOException boom = new IOException("disk full");
        doThrow(boom).when(postgresReader).exportToCsv(any(), any());

        ExportService service = new ExportService(List.of(postgresReader));
        ExportRequest request = newPostgresRequest();
        OutputStream out = new ByteArrayOutputStream();

        assertThatThrownBy(() -> service.export(request, out))
                .isInstanceOf(MigrationException.class)
                .hasMessageContaining(TABLE)
                .hasCause(boom);
    }

    @Test
    void shouldRejectBlankTableName() {
        ExportService service = new ExportService(List.of(postgresReader));
        ExportRequest request = newPostgresRequest();
        request.setTableName("  ");
        OutputStream out = new ByteArrayOutputStream();

        assertThatThrownBy(() -> service.export(request, out))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tableName");
    }

    @Test
    void shouldRejectNullTableName() {
        ExportService service = new ExportService(List.of(postgresReader));
        ExportRequest request = newPostgresRequest();
        request.setTableName(null);
        OutputStream out = new ByteArrayOutputStream();

        assertThatThrownBy(() -> service.export(request, out))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNullSourceType() {
        ExportService service = new ExportService(List.of(postgresReader));
        ExportRequest request = newPostgresRequest();
        request.setSourceType(null);
        OutputStream out = new ByteArrayOutputStream();

        assertThatThrownBy(() -> service.export(request, out))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sourceType");
    }

    @Test
    void shouldRejectCassandraRequestWithoutConfig() {
        ExportService service = new ExportService(List.of(cassandraReader));
        ExportRequest request = newCassandraRequest();
        request.setCassandra(null);
        OutputStream out = new ByteArrayOutputStream();

        assertThatThrownBy(() -> service.export(request, out))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cassandra");
    }
}
