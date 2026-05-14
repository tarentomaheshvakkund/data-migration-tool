package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FailedRowTest {

    @Test
    void shouldStoreAllFields() {
        Map<String, String> sourceData = Map.of("id", "abc", "name", "Alice");
        FailedRow row = new FailedRow(42L, sourceData, "Cannot cast 'abc' to UUID");

        assertThat(row.rowIndex()).isEqualTo(42L);
        assertThat(row.sourceData()).isEqualTo(sourceData);
        assertThat(row.errorMessage()).isEqualTo("Cannot cast 'abc' to UUID");
    }

    @Test
    void shouldSupportEqualityByValue() {
        Map<String, String> data = Map.of("col", "val");
        FailedRow a = new FailedRow(1L, data, "err");
        FailedRow b = new FailedRow(1L, data, "err");

        assertThat(a)
                .isEqualTo(b)
                .hasSameHashCodeAs(b);
    }

    @Test
    void shouldDistinguishByIndex() {
        Map<String, String> data = Map.of("col", "val");
        FailedRow a = new FailedRow(1L, data, "err");
        FailedRow b = new FailedRow(2L, data, "err");

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void shouldDistinguishByErrorMessage() {
        Map<String, String> data = Map.of("col", "val");
        FailedRow a = new FailedRow(1L, data, "error A");
        FailedRow b = new FailedRow(1L, data, "error B");

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void shouldRejectNullErrorMessage() {
        var data = Map.<String, String>of();
        assertThatThrownBy(() -> new FailedRow(1L, data, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("errorMessage");
    }

    @Test
    void shouldStoreEmptyMapWhenSourceDataIsNull() {
        FailedRow row = new FailedRow(1L, null, "err");

        assertThat(row.sourceData()).isEmpty();
    }

    @Test
    void shouldDefensivelyCopySourceData() {
        Map<String, String> mutable = new HashMap<>();
        mutable.put("col", "val");
        FailedRow row = new FailedRow(1L, mutable, "err");

        mutable.put("extra", "injected");

        assertThat(row.sourceData()).doesNotContainKey("extra");
    }

    @Test
    void shouldReturnUnmodifiableSourceData() {
        FailedRow row = new FailedRow(1L, Map.of("col", "val"), "err");
        var sourceData = row.sourceData();

        assertThatThrownBy(() -> sourceData.put("x", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
