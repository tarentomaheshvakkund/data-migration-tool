package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationResultTest {

    @Test
    void shouldFormatMillisecondsOnly() {
        MigrationResult r = MigrationResult.of("t", "INSERT", 1, 1, 0, 0, 250);
        assertThat(r.elapsedTime()).isEqualTo("250ms");
    }

    @Test
    void shouldFormatSecondsAndMillis() {
        MigrationResult r = MigrationResult.of("t", "INSERT", 1, 1, 0, 0, 2_500);
        assertThat(r.elapsedTime()).isEqualTo("2s 500ms");
    }

    @Test
    void shouldFormatMinutesSecondsMillis() {
        MigrationResult r = MigrationResult.of("t", "INSERT", 1, 1, 0, 0, 125_500);
        assertThat(r.elapsedTime()).isEqualTo("2m 5s 500ms");
    }

    @Test
    void shouldPreservePayloadFields() {
        MigrationResult r = MigrationResult.of("tbl", "UPSERT", 10, 7, 2, 1, 100);
        assertThat(r.tableName()).isEqualTo("tbl");
        assertThat(r.operation()).isEqualTo("UPSERT");
        assertThat(r.totalRowsRead()).isEqualTo(10);
        assertThat(r.rowsInserted()).isEqualTo(7);
        assertThat(r.rowsUpdated()).isEqualTo(2);
        assertThat(r.rowsFailed()).isEqualTo(1);
        assertThat(r.elapsedMillis()).isEqualTo(100);
    }
}
