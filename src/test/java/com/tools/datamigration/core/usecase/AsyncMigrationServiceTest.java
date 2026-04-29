package com.tools.datamigration.core.usecase;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
import com.tools.datamigration.core.domain.JobStatus;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationJob;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.port.driven.JobRepository;
import com.tools.datamigration.core.port.driving.ExecuteMigrationUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.SyncTaskExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AsyncMigrationServiceTest {

    @Mock
    private ExecuteMigrationUseCase migrationUseCase;

    private InMemoryRepo repo;
    private AsyncMigrationService service;

    @BeforeEach
    void setUp() {
        repo = new InMemoryRepo();
        service = new AsyncMigrationService(migrationUseCase, repo, new SyncTaskExecutor());
    }

    @Test
    void shouldTransitionToCompletedWithResultOnSuccess() throws Exception {
        var result = MigrationResult.of("users", "INSERT", 2, 2, 0, 0, 10);
        when(migrationUseCase.execute(any(), any())).thenReturn(result);
        var job = service.submit(template(), csvBytes(), "users.yaml");
        assertThat(job.getJobId()).isNotBlank();
        var saved = repo.findById(job.getJobId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(saved.getResult()).isEqualTo(result);
        assertThat(saved.getStartedAt()).isNotNull();
        assertThat(saved.getCompletedAt()).isNotNull();
        assertThat(repo.history(job.getJobId()))
                .containsSubsequence(JobStatus.PENDING, JobStatus.RUNNING, JobStatus.COMPLETED);
    }

    @Test
    void shouldTransitionToFailedOnMigrationException() throws Exception {
        when(migrationUseCase.execute(any(), any())).thenThrow(new MigrationException("DB down"));
        var job = service.submit(template(), csvBytes(), "users.yaml");
        var saved = repo.findById(job.getJobId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(JobStatus.FAILED);
        assertThat(saved.getErrorMessage()).isEqualTo("DB down");
        assertThat(saved.getCompletedAt()).isNotNull();
    }

    @Test
    void shouldTransitionToFailedOnRuntimeException() throws Exception {
        when(migrationUseCase.execute(any(), any())).thenThrow(new RuntimeException("unexpected"));
        var job = service.submit(template(), csvBytes(), "users.yaml");
        var saved = repo.findById(job.getJobId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(JobStatus.FAILED);
        assertThat(saved.getErrorMessage()).isEqualTo("unexpected");
        assertThat(saved.getCompletedAt()).isNotNull();
    }

    @Test
    void shouldThrowWhenTemplateIsNull() {
        var csv = csvBytes();
        assertThrows(NullPointerException.class,
                () -> service.submit(null, csv, "t.yaml"));
    }

    @Test
    void shouldThrowWhenCsvBytesIsNull() {
        var t = template();
        assertThrows(NullPointerException.class,
                () -> service.submit(t, null, "t.yaml"));
    }

    @Test
    void shouldThrowWhenTemplateNameIsNull() {
        var t = template();
        var csv = csvBytes();
        assertThrows(NullPointerException.class,
                () -> service.submit(t, csv, null));
    }

    @Test
    void shouldSetPositiveTotalRowsEstimateForNonEmptyCsv() throws Exception {
        when(migrationUseCase.execute(any(), any()))
                .thenReturn(MigrationResult.of("users", "INSERT", 2, 2, 0, 0, 5));
        byte[] largeCsv = ("id,name\n" + "1,Alice\n".repeat(200)).getBytes();
        var job = service.submit(template(), largeCsv, "users.yaml");
        assertThat(job.getTotalRowsEstimate()).isGreaterThan(0L);
    }

    @Test
    void shouldSaveJobAsPendingAsFirstStatusTransition() throws Exception {
        when(migrationUseCase.execute(any(), any()))
                .thenReturn(MigrationResult.of("users", "INSERT", 2, 2, 0, 0, 5));
        var job = service.submit(template(), csvBytes(), "users.yaml");
        assertThat(repo.history(job.getJobId()).get(0)).isEqualTo(JobStatus.PENDING);
    }

    private static byte[] csvBytes() {
        return "id,name\n1,Alice\n2,Bob\n".getBytes();
    }

    private static MigrationTemplate template() {
        var t = new MigrationTemplate();
        t.setTableName("users");
        t.setOperation(Operation.INSERT);
        t.setBatchSize(500);
        var id = new ColumnDefinition();
        id.setSourceField("id");
        id.setTargetField("id");
        id.setType(ColumnType.STRING);
        id.setPrimaryKey(true);
        var name = new ColumnDefinition();
        name.setSourceField("name");
        name.setTargetField("name");
        name.setType(ColumnType.STRING);
        t.setColumns(List.of(id, name));
        return t;
    }

    private static class InMemoryRepo implements JobRepository {
        private final ConcurrentMap<String, MigrationJob> jobs = new ConcurrentHashMap<>();
        private final ConcurrentMap<String, List<JobStatus>> history = new ConcurrentHashMap<>();

        @Override
        public void save(MigrationJob job) {
            jobs.put(job.getJobId(), job);
            history.computeIfAbsent(job.getJobId(), k -> new ArrayList<>()).add(job.getStatus());
        }

        @Override
        public Optional<MigrationJob> findById(String jobId) {
            return Optional.ofNullable(jobs.get(jobId));
        }

        @Override
        public List<MigrationJob> findAll() {
            return List.copyOf(jobs.values());
        }

        List<JobStatus> history(String jobId) {
            return history.getOrDefault(jobId, List.of());
        }
    }
}
