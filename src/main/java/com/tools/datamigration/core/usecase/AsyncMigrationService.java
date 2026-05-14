package com.tools.datamigration.core.usecase;

import com.tools.datamigration.adapter.driven.audit.AuditingDataSourcePort;
import com.tools.datamigration.adapter.driven.datasource.CsvDataSourceAdapter;
import com.tools.datamigration.core.domain.AuditEvent;
import com.tools.datamigration.core.domain.JobStatus;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationJob;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.port.driven.AuditLogger;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.JobRepository;
import com.tools.datamigration.core.port.driving.ExecuteMigrationUseCase;
import com.tools.datamigration.core.util.Constants;
import com.tools.datamigration.core.port.driving.SubmitMigrationUseCase;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Orchestrates fire-and-poll migration jobs.
 *
 * <p>Workflow:
 * <ol>
 *   <li>Persists uploaded CSV bytes to a temp file so the request thread is released immediately.</li>
 *   <li>Registers a PENDING {@link MigrationJob} in the repository and returns it to the caller.</li>
 *   <li>Submits heavy work to {@code migrationTaskExecutor}.</li>
 *   <li>On the worker thread: opens a {@link CsvDataSourceAdapter} wrapped by
 *       {@link AuditingDataSourcePort}, transitions to RUNNING, delegates to
 *       {@link ExecuteMigrationUseCase}, transitions to COMPLETED or FAILED,
 *       and deletes the temp file.</li>
 * </ol>
 */
@Slf4j
@Service
public class AsyncMigrationService implements SubmitMigrationUseCase {

    /** Average bytes per CSV row used to derive {@code totalRowsEstimate}. */
    private static final long AVG_BYTES_PER_ROW = 100L;

    /** Frequency (ms) at which the progress poller refreshes {@code rowsProcessed}. */
    private static final long PROGRESS_POLL_MS = 500L;


    private final ExecuteMigrationUseCase migrationUseCase;
    private final JobRepository jobRepository;
    private final TaskExecutor executor;
    private final AuditLogger auditLogger;
    private final int auditPkSamples;
    private final Path tempDir;

    /**
     * Primary Spring-managed constructor.
     *
     * @param migrationUseCase synchronous migration orchestrator; must not be null
     * @param jobRepository    persistent job state store; must not be null
     * @param executor         background thread pool for job execution; must not be null
     * @param auditLogger      structured audit event sink; must not be null
     * @param auditPkSamples   number of PK samples per audit chunk event; from {@code migration.audit.pk-samples}
     * @throws IllegalStateException if the temp directory cannot be created
     */
    @Autowired
    public AsyncMigrationService(ExecuteMigrationUseCase migrationUseCase,
                                 JobRepository jobRepository,
                                 @Qualifier("migrationTaskExecutor") TaskExecutor executor,
                                 AuditLogger auditLogger,
                                 @Value("${migration.audit.pk-samples:10}") int auditPkSamples) {
        this.migrationUseCase = migrationUseCase;
        this.jobRepository    = jobRepository;
        this.executor         = executor;
        this.auditLogger      = auditLogger;
        this.auditPkSamples   = auditPkSamples;
        this.tempDir          = Paths.get(System.getProperty("java.io.tmpdir"), "datamigration-jobs");
        initializeTempDirectory();
    }

    /**
     * Convenience constructor for tests — defaults to a no-op audit logger and 10 PK samples.
     *
     * @param migrationUseCase synchronous migration orchestrator; must not be null
     * @param jobRepository    job state store; must not be null
     * @param executor         task executor driving background job execution; must not be null
     */
    public AsyncMigrationService(ExecuteMigrationUseCase migrationUseCase,
                                 JobRepository jobRepository,
                                 TaskExecutor executor) {
        this(migrationUseCase, jobRepository, executor, e -> {}, 10);
    }

    /**
     * Submits a CSV-source migration job for asynchronous execution.
     *
     * <p>Persists the CSV bytes to a uniquely-named temp file so the HTTP request thread
     * is released immediately. The returned job is already saved in PENDING state with a
     * populated {@code jobId}; callers should poll the status endpoint using that id.
     *
     * @param template     validated migration template describing the target and column mapping; must not be null
     * @param csvBytes     raw bytes of the uploaded CSV file; must not be null
     * @param templateName original template filename (informational, routed into the audit log); must not be null
     * @return the registered {@link MigrationJob} in PENDING state with a generated jobId
     * @throws IOException          if the temp file cannot be written to disk
     * @throws NullPointerException if any argument is null
     */
    @Override
    public MigrationJob submit(MigrationTemplate template, byte[] csvBytes, String templateName)
            throws IOException {
        Objects.requireNonNull(template, "template must not be null");
        Objects.requireNonNull(csvBytes, "csvBytes must not be null");
        Objects.requireNonNull(templateName, "templateName must not be null");

        log.info("[submit] Starting — templateName={}, source={}, target={}",
                templateName, template.getSourceType(), template.getTargetType());

        var job = MigrationJob.newPending(templateName, template.getSourceType(), template.getTargetType());
        var tempFile = tempDir.resolve(job.getJobId() + ".csv");
        Files.write(tempFile, csvBytes);
        job.setTempFilePath(tempFile.toString());
        job.setTotalRowsEstimate(Math.max(0L, csvBytes.length / AVG_BYTES_PER_ROW));
        jobRepository.save(job);

        MDC.put(Constants.MDC_JOB_ID, job.getJobId());
        try {
            log.info("[submit] Completed — jobId={}, templateName={}, estimatedRows={}",
                    job.getJobId(), templateName, job.getTotalRowsEstimate());
        } finally {
            MDC.remove(Constants.MDC_JOB_ID);
        }

        executor.execute(() -> runJob(job, template));
        return job;
    }

    /**
     * Executes the full migration lifecycle on a worker thread.
     *
     * <p>Transitions the job through RUNNING to COMPLETED or FAILED, emits structured
     * audit events at each lifecycle boundary, and cleans up the temp file on completion.
     * Visible package-private for integration tests using a synchronous executor.
     *
     * @param job      the job to execute; must be in PENDING state at entry
     * @param template the validated migration template
     */
    void runJob(MigrationJob job, MigrationTemplate template) {
        MDC.put(Constants.MDC_JOB_ID, job.getJobId());
        var tempFile = Paths.get(job.getTempFilePath());
        Thread progressPoller = null;
        long startNanos = System.nanoTime();
        try (InputStream in = Files.newInputStream(tempFile);
             DataSourcePort csvSource = new CsvDataSourceAdapter(in, template);
             DataSourcePort source = new AuditingDataSourcePort(
                     csvSource, auditLogger, job.getJobId(), template, auditPkSamples)) {

            log.info("[runJob] Starting — jobId={}, table={}, operation={}, columns={}",
                    job.getJobId(), template.getTableName(), template.getOperation(),
                    template.getColumns().size());

            transitionToRunning(job);
            emitJobStartedEvent(job, template);
            template.setJobId(job.getJobId());   // Phase 3: enable per-row failure tracking
            progressPoller = startProgressPoller(job, source);

            var result = migrationUseCase.execute(template, source);
            long elapsedMs = elapsedMillis(startNanos);
            long totalRows = source.getTotalRowsRead();

            transitionToCompleted(job, totalRows, result);
            emitJobCompletedEvent(job, template, totalRows, result, elapsedMs);

            log.info("[runJob] Completed — jobId={}, rowsRead={}, rowsInserted={}, rowsFailed={}, elapsedMs={}",
                    job.getJobId(), result.totalRowsRead(), result.rowsInserted(), result.rowsFailed(), elapsedMs);

        } catch (MigrationException | IOException | RuntimeException ex) {
            long elapsedMs = elapsedMillis(startNanos);
            transitionToFailed(job, ex);
            emitJobFailedEvent(job, template, ex, elapsedMs);
            log.error("[runJob] Failed — jobId={}, elapsedMs={}", job.getJobId(), elapsedMs, ex);
        } finally {
            if (progressPoller != null) progressPoller.interrupt();
            deleteTempFileSilently(tempFile, job.getJobId());
            MDC.remove(Constants.MDC_JOB_ID);
        }
    }

    private void initializeTempDirectory() {
        try {
            Files.createDirectories(tempDir);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create temp dir " + tempDir, e);
        }
    }

    private void transitionToRunning(MigrationJob job) {
        job.setStatus(JobStatus.RUNNING);
        job.setStartedAt(Instant.now());
        jobRepository.save(job);
        log.debug("[runJob] Status → RUNNING — jobId={}", job.getJobId());
    }

    private void transitionToCompleted(MigrationJob job, long totalRows, MigrationResult result) {
        job.setRowsProcessed(totalRows);
        job.setResult(result);
        job.setStatus(JobStatus.COMPLETED);
        job.setCompletedAt(Instant.now());
        jobRepository.save(job);
    }

    private void transitionToFailed(MigrationJob job, Exception ex) {
        job.setStatus(JobStatus.FAILED);
        job.setErrorMessage(ex.getMessage());
        job.setCompletedAt(Instant.now());
        jobRepository.save(job);
    }

    private void emitJobStartedEvent(MigrationJob job, MigrationTemplate template) {
        auditLogger.log(new AuditEvent(
                AuditEvent.Type.JOB_STARTED, job.getJobId(),
                template.getTableName(),
                Optional.ofNullable(template.getTargetType()).map(Enum::name).orElse(null),
                Optional.ofNullable(template.getOperation()).map(Enum::name).orElse(null),
                null, null, null, null, null, null, null, null, null, null, null, null));
    }

    private void emitJobCompletedEvent(MigrationJob job, MigrationTemplate template,
                                       long totalRows, MigrationResult result, long elapsedMs) {
        auditLogger.log(new AuditEvent(
                AuditEvent.Type.JOB_COMPLETED, job.getJobId(),
                template.getTableName(),
                Optional.ofNullable(template.getTargetType()).map(Enum::name).orElse(null),
                Optional.ofNullable(template.getOperation()).map(Enum::name).orElse(null),
                null, null, null, null, null, null, null,
                totalRows, result.rowsInserted(), result.rowsFailed(), elapsedMs, null));
    }

    private void emitJobFailedEvent(MigrationJob job, MigrationTemplate template,
                                    Exception ex, long elapsedMs) {
        auditLogger.log(new AuditEvent(
                AuditEvent.Type.JOB_FAILED, job.getJobId(),
                template.getTableName(),
                Optional.ofNullable(template.getTargetType()).map(Enum::name).orElse(null),
                Optional.ofNullable(template.getOperation()).map(Enum::name).orElse(null),
                null, null, null, null, null, null, null, null, null, null,
                elapsedMs, ex.getMessage()));
    }

    private Thread startProgressPoller(MigrationJob job, DataSourcePort source) {
        return Thread.ofVirtual()
                .name("migration-progress-" + job.getJobId())
                .start(() -> pollProgressUntilInterrupted(job, source));
    }

    private void pollProgressUntilInterrupted(MigrationJob job, DataSourcePort source) {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(PROGRESS_POLL_MS);
                refreshRowsProcessedIfChanged(job, source);
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private void refreshRowsProcessedIfChanged(MigrationJob job, DataSourcePort source) {
        long rows = source.getTotalRowsRead();
        if (rows != job.getRowsProcessed()) {
            job.setRowsProcessed(rows);
            jobRepository.save(job);
        }
    }

    private void deleteTempFileSilently(Path tempFile, String jobId) {
        try {
            Files.deleteIfExists(tempFile);
        } catch (IOException e) {
            log.warn("Could not delete temp file — path={}, jobId={}", tempFile, jobId, e);
        }
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }
}
