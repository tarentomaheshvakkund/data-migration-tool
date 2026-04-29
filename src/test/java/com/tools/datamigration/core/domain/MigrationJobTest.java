package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
class MigrationJobTest {

    @Test
    void shouldPopulateAllFieldsAndLeaveTerminalsNullOnNewPending() {
        var job = MigrationJob.newPending("users.yaml", SourceType.CSV, TargetType.DATABASE);
        assertThat(job.getJobId()).isNotBlank();
        assertThat(job.getStatus()).isEqualTo(JobStatus.PENDING);
        assertThat(job.getTemplateName()).isEqualTo("users.yaml");
        assertThat(job.getSourceType()).isEqualTo(SourceType.CSV);
        assertThat(job.getTargetType()).isEqualTo(TargetType.DATABASE);
        assertThat(job.getSubmittedAt()).isNotNull();
        assertThat(job.getStartedAt()).isNull();
        assertThat(job.getCompletedAt()).isNull();
        assertThat(job.getRowsProcessed()).isZero();
        assertThat(job.getTotalRowsEstimate()).isZero();
        assertThat(job.getResult()).isNull();
        assertThat(job.getErrorMessage()).isNull();
        assertThat(job.getTempFilePath()).isNull();
    }

    @Test
    void shouldGenerateUniqueJobIdForEachInvocation() {
        var a = MigrationJob.newPending("t.yaml", SourceType.CSV, TargetType.DATABASE);
        var b = MigrationJob.newPending("t.yaml", SourceType.CSV, TargetType.DATABASE);
        assertThat(a.getJobId()).isNotEqualTo(b.getJobId());
    }

    @Test
    void shouldThrowWhenTemplateNameIsNull() {
        assertThrows(NullPointerException.class,
                () -> MigrationJob.newPending(null, SourceType.CSV, TargetType.DATABASE));
    }

    @Test
    void shouldThrowWhenSourceTypeIsNull() {
        assertThrows(NullPointerException.class,
                () -> MigrationJob.newPending("t.yaml", null, TargetType.DATABASE));
    }

    @Test
    void shouldThrowWhenTargetTypeIsNull() {
        assertThrows(NullPointerException.class,
                () -> MigrationJob.newPending("t.yaml", SourceType.CSV, null));
    }

    @Test
    void shouldPreserveAllSourceAndTargetTypeCombinations() {
        for (var src : SourceType.values()) {
            for (var tgt : TargetType.values()) {
                var job = MigrationJob.newPending("t.yaml", src, tgt);
                assertThat(job.getSourceType()).isEqualTo(src);
                assertThat(job.getTargetType()).isEqualTo(tgt);
            }
        }
    }

    @Test
    void shouldSetSubmittedAtToCurrentInstant() {
        var before = java.time.Instant.now().minusMillis(1);
        var job = MigrationJob.newPending("t.yaml", SourceType.CSV, TargetType.DATABASE);
        var after = java.time.Instant.now().plusMillis(1);
        assertThat(job.getSubmittedAt()).isAfterOrEqualTo(before).isBeforeOrEqualTo(after);
    }
}
