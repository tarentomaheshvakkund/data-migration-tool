package com.tools.datamigration.adapter.driving.rest;

import com.tools.datamigration.adapter.driven.datasource.CsvDataSourceAdapter;
import com.tools.datamigration.adapter.driven.datasource.KafkaDataSourceAdapter;
import com.tools.datamigration.core.domain.FailedRow;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationJob;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.SourceType;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.FailedRowRepository;
import com.tools.datamigration.core.port.driven.JobRepository;
import com.tools.datamigration.core.port.driving.ExecuteMigrationUseCase;
import com.tools.datamigration.core.port.driving.SubmitMigrationUseCase;
import com.tools.datamigration.core.port.driven.TemplateParserPort;
import com.tools.datamigration.core.util.Constants;
import com.tools.datamigration.infrastructure.config.ServerProperties;
import com.tools.datamigration.infrastructure.shared.ApiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;
import java.util.UUID;

/**
 * Inbound REST adapter for the data migration tool.
 *
 * <p>Exposes a single endpoint — {@code POST /api/migration/execute} — that accepts
 * two uploaded files:
 * <ul>
 *   <li>{@code template} — YAML file describing the target table/topic and column mapping</li>
 *   <li>{@code data}     — CSV file containing the rows to migrate (optional when sourceType=KAFKA)</li>
 * </ul>
 *
 * <p>This class is an adapter: it translates HTTP multipart concerns into domain
 * objects and delegates to {@link ExecuteMigrationUseCase}. No business logic lives
 * here.
 */
@Slf4j
@RestController
@RequestMapping("/api/migration")
public class MigrationController {

    private final TemplateParserPort templateParser;
    private final ExecuteMigrationUseCase useCase;
    private final SubmitMigrationUseCase submitUseCase;
    private final JobRepository jobRepository;
    private final FailedRowRepository failedRowRepository;
    private final String bootstrapServers;
    private final ObjectMapper objectMapper;

    /**
     * @param templateParser      parses the YAML template file into a domain object
     * @param useCase             the synchronous core migration use case
     * @param submitUseCase       the async submission use case (Phase 1)
     * @param jobRepository       repository for querying job state (Phase 1)
     * @param failedRowRepository repository for per-row failure records (Phase 3)
     * @param serverProperties    application properties
     * @param objectMapper        Spring-configured ObjectMapper for Kafka message parsing
     */
    public MigrationController(TemplateParserPort templateParser,
                               ExecuteMigrationUseCase useCase,
                               SubmitMigrationUseCase submitUseCase,
                               JobRepository jobRepository,
                               FailedRowRepository failedRowRepository,
                               ServerProperties serverProperties,
                               ObjectMapper objectMapper) {
        this.templateParser      = templateParser;
        this.useCase             = useCase;
        this.submitUseCase       = submitUseCase;
        this.jobRepository       = jobRepository;
        this.failedRowRepository = failedRowRepository;
        this.bootstrapServers    = serverProperties.getKafkaBootstrapServers();
        this.objectMapper        = objectMapper;
    }

    /**
     * Executes a data migration job by parsing the template, opening the appropriate
     * data source (CSV file or Kafka topic), and delegating to the core use case.
     *
     * @param templateFile YAML template describing the table/topic and column mapping
     * @param dataFile     CSV file containing the rows to migrate (optional when sourceType=KAFKA)
     * @return standardized {@link ApiResponse} wrapping a {@link MigrationResult}
     * @throws IOException        if an uploaded file stream cannot be read
     * @throws MigrationException if the migration execution fails
     */
    @PostMapping(value = "/execute", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<MigrationResult>> execute(
            @RequestParam("template") MultipartFile templateFile,
            @RequestPart(value = "data", required = false) MultipartFile dataFile)
            throws IOException, MigrationException {

        MDC.put(Constants.MDC_JOB_ID, "migrate-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
        try {
            validateUpload(templateFile, "template");
            validateTemplateSize(templateFile);

            MigrationTemplate template = parseTemplate(templateFile);

            try (DataSourcePort source = createDataSource(template, dataFile)) {
                log.info("Migration request received — sourceType={}", template.getSourceType());
                MigrationResult result = useCase.execute(template, source);
                return ResponseEntity.ok(ApiResponse.success(Constants.MIGRATION_SUCCESS_MSG, result));
            }
        } finally {
            MDC.remove(Constants.MDC_JOB_ID);
        }
    }

    /**
     * Creates the appropriate data source adapter based on the template's sourceType.
     */
    private DataSourcePort createDataSource(MigrationTemplate template, MultipartFile dataFile)
            throws IOException {
        if (template.getSourceType() == SourceType.KAFKA) {
            return new KafkaDataSourceAdapter(bootstrapServers, template, objectMapper);
        }
        validateUpload(dataFile, "data");
        log.info("CSV data source — dataSize={} bytes", dataFile.getSize());
        return new CsvDataSourceAdapter(dataFile.getInputStream(), template);
    }

    /** Parses the uploaded YAML template into a domain object. */
    private MigrationTemplate parseTemplate(MultipartFile templateFile) throws IOException {
        try (InputStream templateStream = templateFile.getInputStream()) {
            return templateParser.parse(templateStream);
        }
    }

    /** Rejects missing or empty file uploads with a clear error message. */
    private void validateUpload(MultipartFile file, String paramName) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(
                    Constants.FILE_MISSING_OR_EMPTY.formatted(paramName));
        }
    }

    /**
     * Guards against oversized template files that could cause excessive memory
     * consumption during YAML parsing (DoS mitigation).
     */
    private void validateTemplateSize(MultipartFile templateFile) {
        if (templateFile.getSize() > Constants.MAX_TEMPLATE_SIZE) {
            throw new IllegalArgumentException(
                    Constants.TEMPLATE_SIZE_EXCEEDED.formatted(Constants.MAX_TEMPLATE_SIZE));
        }
    }

    /**
     * Submits a migration job for asynchronous execution. Returns immediately
     * with a generated {@code jobId}. The actual migration runs on a background
     * thread pool; clients poll {@link #status(String)} for completion.
     *
     * <p>Currently supported only for {@link SourceType#CSV}. Kafka sources are
     * inherently long-running consumers and remain on the synchronous endpoint.
     */
    @PostMapping(value = "/submit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<MigrationJob>> submit(
            @RequestParam("template") MultipartFile templateFile,
            @RequestPart("data") MultipartFile dataFile) throws IOException {

        validateUpload(templateFile, "template");
        validateTemplateSize(templateFile);
        validateUpload(dataFile, "data");

        MigrationTemplate template = parseTemplate(templateFile);
        if (template.getSourceType() == SourceType.KAFKA) {
            throw new IllegalArgumentException(
                    "Async submission is only supported for CSV sources. Use /execute for Kafka.");
        }

        MigrationJob job = submitUseCase.submit(
                template, dataFile.getBytes(), templateFile.getOriginalFilename());
        log.info("Migration job accepted — jobId={}", job.getJobId());

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(ApiResponse.success(Constants.JOB_SUBMIT_ACCEPTED_MSG, job));
    }

    /**
     * Returns the current state of a previously submitted migration job.
     *
     * @param jobId UUID returned by {@link #submit}
     * @return 200 with the {@link MigrationJob}, or 404 if no such job exists
     */
    @GetMapping("/status/{jobId}")
    public ResponseEntity<ApiResponse<MigrationJob>> status(@PathVariable String jobId) {
        return jobRepository.findById(jobId)
                .map(job -> ResponseEntity.ok(
                        ApiResponse.success(Constants.JOB_STATUS_RETRIEVED_MSG, job)))
                .orElseGet(() -> ResponseEntity
                        .status(HttpStatus.NOT_FOUND)
                        .body(ApiResponse.error(Constants.JOB_NOT_FOUND_MSG.formatted(jobId))));
    }

    /**
     * Lists all submitted migration jobs, most recent first.
     */
    @GetMapping("/jobs")
    public ResponseEntity<ApiResponse<List<MigrationJob>>> jobs() {
        return ResponseEntity.ok(
                ApiResponse.success(Constants.JOB_LIST_RETRIEVED_MSG, jobRepository.findAll()));
    }

    /**
     * Streams the failed rows for a completed or failed async migration job as a CSV download.
     *
     * <p>Row index, error message, and all source CSV field values are included. Returns 404
     * when the jobId is unknown and an empty CSV (headers only) when no rows failed.
     *
     * @param jobId the job identifier returned by {@code POST /submit}
     * @return CSV file attachment with failed row details
     */
    @GetMapping(value = "/errors/{jobId}", produces = Constants.MEDIA_TYPE_TEXT_CSV)
    public ResponseEntity<StreamingResponseBody> errors(@PathVariable String jobId) {
        log.info("[errors] Starting — jobId={}", jobId);
        if (jobRepository.findById(jobId).isEmpty()) {
            log.warn("[errors] Not found — jobId={}", jobId);
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }

        List<FailedRow> failedRows = failedRowRepository.findAll(jobId);
        log.info("[errors] Streaming — jobId={}, failedRows={}", jobId, failedRows.size());
        String filename = Constants.FAILED_ROWS_FILENAME_TEMPLATE.formatted(jobId);

        StreamingResponseBody body = outputStream -> {
            try (PrintWriter writer = new PrintWriter(
                    new OutputStreamWriter(outputStream, StandardCharsets.UTF_8))) {
                writeFailedRowsCsv(writer, failedRows);
            }
        };

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        Constants.CONTENT_DISPOSITION_ATTACHMENT_FMT.formatted(filename))
                .contentType(MediaType.parseMediaType(Constants.MEDIA_TYPE_CSV_UTF8))
                .body(body);
    }

    private void writeFailedRowsCsv(PrintWriter writer, List<FailedRow> failedRows) {
        var sourceKeys = collectSourceKeys(failedRows);

        var header = new StringBuilder("rowIndex,errorMessage");
        for (String key : sourceKeys) {
            header.append(',').append(csvEscape(key));
        }
        writer.println(header);

        for (FailedRow row : failedRows) {
            var line = new StringBuilder();
            line.append(row.rowIndex()).append(',').append(csvEscape(row.errorMessage()));
            for (String key : sourceKeys) {
                line.append(',').append(csvEscape(row.sourceData().get(key)));
            }
            writer.println(line);
        }
    }

    private static SequencedSet<String> collectSourceKeys(List<FailedRow> failedRows) {
        var keys = new LinkedHashSet<String>();
        for (FailedRow row : failedRows) {
            keys.addAll(row.sourceData().keySet());
        }
        return keys;
    }

    private static String csvEscape(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
