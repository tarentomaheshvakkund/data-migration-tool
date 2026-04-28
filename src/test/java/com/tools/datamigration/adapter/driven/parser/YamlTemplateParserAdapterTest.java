package com.tools.datamigration.adapter.driven.parser;

import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.domain.SourceType;
import com.tools.datamigration.core.domain.TargetType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class YamlTemplateParserAdapterTest {

    private static final String VALID_YAML = """
            tableName: cb_users
            operation: UPSERT
            batchSize: 500
            columns:
              - targetField: id
                sourceField: user_id
                type: UUID
                primaryKey: true
              - targetField: email
                type: STRING
            """;

    private final YamlTemplateParserAdapter parser = new YamlTemplateParserAdapter();

    private InputStream stream(String yaml) {
        return new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void shouldParseValidYaml() {
        MigrationTemplate t = parser.parse(stream(VALID_YAML));

        assertThat(t.getTableName()).isEqualTo("cb_users");
        assertThat(t.getOperation()).isEqualTo(Operation.UPSERT);
        assertThat(t.getBatchSize()).isEqualTo(500);
        assertThat(t.getColumns()).hasSize(2);
        assertThat(t.getSourceType()).isEqualTo(SourceType.CSV);
        assertThat(t.getTargetType()).isEqualTo(TargetType.DATABASE);
    }

    @Test
    void shouldIgnoreUnknownProperties() {
        String yaml = "tableName: x\nunknownKey: value\ncolumns:\n  - targetField: a";
        MigrationTemplate t = parser.parse(stream(yaml));
        assertThat(t.getTableName()).isEqualTo("x");
    }

    @Test
    void shouldThrowOnMalformedYaml() {
        InputStream in = stream("tableName: [unclosed");
        assertThatThrownBy(() -> parser.parse(in))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("template YAML");
    }

    @Test
    void shouldPreserveOriginalIOExceptionAsCause() {
        InputStream in = stream("tableName: [unclosed");
        assertThatThrownBy(() -> parser.parse(in))
                .isInstanceOf(IllegalArgumentException.class)
                .hasCauseInstanceOf(java.io.IOException.class);
    }
}
