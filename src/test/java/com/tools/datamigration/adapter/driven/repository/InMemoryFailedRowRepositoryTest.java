package com.tools.datamigration.adapter.driven.repository;

import com.tools.datamigration.core.domain.FailedRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryFailedRowRepositoryTest {

    private InMemoryFailedRowRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryFailedRowRepository(5);
    }

    @Test
    void shouldReturnEmptyListForUnknownJob() {
        assertThat(repository.findAll("unknown")).isEmpty();
    }

    @Test
    void shouldReturnZeroCountForUnknownJob() {
        assertThat(repository.count("unknown")).isZero();
    }

    @Test
    void shouldStoreAndRetrieveFailedRows() {
        FailedRow row1 = new FailedRow(1L, Map.of("id", "bad"), "parse error");
        FailedRow row2 = new FailedRow(2L, Map.of("id", "worse"), "null constraint");
        repository.add("job-1", row1);
        repository.add("job-1", row2);

        List<FailedRow> result = repository.findAll("job-1");
        assertThat(result).containsExactly(row1, row2);
    }

    @Test
    void shouldCountStoredRows() {
        repository.add("job-2", new FailedRow(1L, Map.of(), "err"));
        repository.add("job-2", new FailedRow(2L, Map.of(), "err"));

        assertThat(repository.count("job-2")).isEqualTo(2);
    }

    @Test
    void shouldIsolateDifferentJobs() {
        repository.add("job-A", new FailedRow(1L, Map.of(), "err"));
        repository.add("job-B", new FailedRow(1L, Map.of(), "err"));
        repository.add("job-B", new FailedRow(2L, Map.of(), "err"));

        assertThat(repository.count("job-A")).isEqualTo(1);
        assertThat(repository.count("job-B")).isEqualTo(2);
    }

    @Test
    void shouldNotExceedMaxBufferSize() {
        for (int i = 0; i < 10; i++) {
            repository.add("job-3", new FailedRow(i + 1L, Map.of(), "err " + i));
        }

        assertThat(repository.count("job-3")).isEqualTo(5);
        assertThat(repository.findAll("job-3")).hasSize(5);
    }

    @Test
    void shouldReturnUnmodifiableSnapshot() {
        repository.add("job-4", new FailedRow(1L, Map.of(), "err"));
        List<FailedRow> snapshot = repository.findAll("job-4");

        repository.add("job-4", new FailedRow(2L, Map.of(), "err2"));

        assertThat(snapshot).hasSize(1);
    }

    @Test
    void shouldClearAllRowsForJob() {
        repository.add("job-5", new FailedRow(1L, Map.of(), "err"));
        repository.add("job-5", new FailedRow(2L, Map.of(), "err"));
        repository.clear("job-5");

        assertThat(repository.findAll("job-5")).isEmpty();
        assertThat(repository.count("job-5")).isZero();
    }

    @Test
    void shouldBeNoOpWhenClearingUnknownJob() {
        repository.clear("nonexistent");
        assertThat(repository.findAll("nonexistent")).isEmpty();
    }

    @Test
    void shouldRejectNullJobIdInAdd() {
        var validRow = new FailedRow(1L, Map.of(), "err");
        assertThatThrownBy(() -> repository.add(null, validRow))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("jobId");
    }

    @Test
    void shouldRejectNullRowInAdd() {
        assertThatThrownBy(() -> repository.add("job-x", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("row");
    }

    @Test
    void shouldRejectNonPositiveMaxBufferSize() {
        assertThatThrownBy(() -> new InMemoryFailedRowRepository(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxBufferSize");
    }

    @Test
    void shouldRejectNegativeMaxBufferSize() {
        assertThatThrownBy(() -> new InMemoryFailedRowRepository(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
