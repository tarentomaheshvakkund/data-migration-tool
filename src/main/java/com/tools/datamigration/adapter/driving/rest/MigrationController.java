package com.tools.datamigration.adapter.driving.rest;

import com.tools.datamigration.adapter.driven.datasource.CsvDataSourceAdapter;
import com.tools.datamigration.adapter.driven.datasource.KafkaDataSourceAdapter;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.SourceType;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driving.ExecuteMigrationUseCase;
import com.tools.datamigration.core.port.driven.TemplateParserPort;
import com.tools.datamigration.core.util.Constants;
import com.tools.datamigration.infrastructure.config.ServerProperties;
import com.tools.datamigration.infrastructure.shared.ApiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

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
    private final String bootstrapServers;
    private final ObjectMapper objectMapper;

    /**
     * @param templateParser   parses the YAML template file into a domain object
     * @param useCase          the core migration use case
     * @param serverProperties application properties
     * @param objectMapper     Spring-configured ObjectMapper for Kafka message parsing
     */
    public MigrationController(TemplateParserPort templateParser,
                               ExecuteMigrationUseCase useCase,
                               ServerProperties serverProperties,
                               ObjectMapper objectMapper) {
        this.templateParser   = templateParser;
        this.useCase          = useCase;
        this.bootstrapServers = serverProperties.getKafkaBootstrapServers();
        this.objectMapper     = objectMapper;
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

        validateUpload(templateFile, "template");
        validateTemplateSize(templateFile);

        MigrationTemplate template = parseTemplate(templateFile);

        try (DataSourcePort source = createDataSource(template, dataFile)) {
            log.info("Migration request received — sourceType={}", template.getSourceType());
            MigrationResult result = useCase.execute(template, source);
            return ResponseEntity.ok(ApiResponse.success(Constants.MIGRATION_SUCCESS_MSG, result));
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
}
