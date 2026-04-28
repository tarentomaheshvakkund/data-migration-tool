package com.tools.datamigration.adapter.driven.datasource;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.MigrationTemplate;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CsvDataSourceAdapterTest {

    private MigrationTemplate newTemplate() {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("t");
        t.setBatchSize(100);
        ColumnDefinition c = new ColumnDefinition();
        c.setTargetField("id");
        c.setSourceField("id");
        t.setColumns(List.of(c));
        return t;
    }

    @Test
    void shouldReadAllRowsAndReportTotal() throws Exception {
        String csv = "id\n1\n2\n3\n";
        ByteArrayInputStream in = new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));

        try (CsvDataSourceAdapter adapter = new CsvDataSourceAdapter(in, newTemplate())) {
            List<Map<String, String>> chunk = adapter.nextChunk();
            assertThat(chunk).hasSize(3);
            assertThat(adapter.getTotalRowsRead()).isEqualTo(3);
            assertThat(adapter.nextChunk()).isEmpty();
        }
    }

    @Test
    void shouldCloseWithoutError() throws Exception {
        ByteArrayInputStream in = new ByteArrayInputStream("id\n".getBytes(StandardCharsets.UTF_8));
        CsvDataSourceAdapter adapter = new CsvDataSourceAdapter(in, newTemplate());
        org.assertj.core.api.Assertions.assertThatCode(adapter::close)
                .doesNotThrowAnyException();
    }
}
