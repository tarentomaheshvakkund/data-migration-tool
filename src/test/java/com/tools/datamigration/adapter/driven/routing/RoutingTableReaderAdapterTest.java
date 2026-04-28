package com.tools.datamigration.adapter.driven.routing;

import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.ExportSourceType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.port.driven.TableReaderPort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RoutingTableReaderAdapterTest {

    @Mock private TableReaderPort postgresReader;
    @Mock private TableReaderPort cassandraReader;

    @Test
    void sourceTypeReturnsNullToSignalRouting() {
        RoutingTableReaderAdapter routing = new RoutingTableReaderAdapter(List.of(postgresReader));
        assertThat(routing.sourceType()).isNull();
    }

    @Test
    void shouldDelegateToMatchingReader() throws Exception {
        when(postgresReader.sourceType()).thenReturn(ExportSourceType.POSTGRESQL);
        when(cassandraReader.sourceType()).thenReturn(ExportSourceType.CASSANDRA);

        RoutingTableReaderAdapter routing =
                new RoutingTableReaderAdapter(List.of(postgresReader, cassandraReader));
        ExportRequest request = new ExportRequest();
        request.setSourceType(ExportSourceType.CASSANDRA);
        request.setTableName("t");
        OutputStream out = new ByteArrayOutputStream();

        routing.exportToCsv(request, out);

        verify(cassandraReader).exportToCsv(request, out);
        verifyNoMoreInteractions(postgresReader);
    }

    @Test
    void shouldThrowWhenNoReaderMatches() {
        when(postgresReader.sourceType()).thenReturn(ExportSourceType.POSTGRESQL);

        RoutingTableReaderAdapter routing = new RoutingTableReaderAdapter(List.of(postgresReader));
        ExportRequest request = new ExportRequest();
        request.setSourceType(ExportSourceType.CASSANDRA);
        OutputStream out = new ByteArrayOutputStream();

        assertThatThrownBy(() -> routing.exportToCsv(request, out))
                .isInstanceOf(MigrationException.class)
                .hasMessageContaining("CASSANDRA");
    }
}
