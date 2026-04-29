package com.tools.datamigration.adapter.driving.rest;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.port.driving.ExportTableUseCase;
import com.tools.datamigration.core.util.Constants;
import com.tools.datamigration.infrastructure.config.ServerProperties;
import com.tools.datamigration.infrastructure.shared.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.MDC;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * Inbound REST adapter for the table-export feature.
 *
 * <p>Exposes {@code POST /api/export/download} that accepts a YAML template
 * describing the source database and table, then streams the full table as a
 * CSV attachment — without loading all rows into JVM heap.
 *
 * <p>Example template (PostgreSQL):
 * <pre>
 * sourceType: POSTGRESQL
 * tableName: records
 * batchSize: 50000
 * columns:        # omit to export all columns
 *   - id
 *   - name
 * </pre>
 *
 * <p>Example template (Cassandra):
 * <pre>
 * sourceType: CASSANDRA
 * tableName: records
 * batchSize: 5000
 * cassandra:
 *   contactPoints:
 *     - "localhost:9042"
 *   localDatacenter: datacenter1
 *   keyspace: my_keyspace
 *   username: cassandra
 *   password: cassandra
 * </pre>
 */
@Slf4j
@RestController
@RequestMapping("/api/export")
public class ExportController {

    private static final ObjectMapper YAML_MAPPER = new ObjectMapper(new YAMLFactory())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final ExportTableUseCase exportUseCase;
    private final Path outputDir;

    public ExportController(ExportTableUseCase exportUseCase, ServerProperties serverProperties)
            throws IOException {
        this.exportUseCase = exportUseCase;
        this.outputDir = Path.of(serverProperties.getExportOutputDir());
        Files.createDirectories(this.outputDir);
    }

    /**
     * Streams the table described by the YAML template as a CSV file download.
     *
     * @param templateFile YAML template uploaded as a multipart file
     * @return chunked CSV download with {@code Content-Disposition: attachment}
     * @throws IOException        if the uploaded template cannot be read
     * @throws MigrationException if the export fails
     */
    @PostMapping(value = "/download", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<StreamingResponseBody> download(
            @RequestParam("template") MultipartFile templateFile)
            throws IOException, MigrationException {

        validateUpload(templateFile);
        validateTemplateSize(templateFile);

        ExportRequest request = parseRequest(templateFile);
        String filename = request.getTableName() + "_" + LocalDate.now() + ".csv";

        // Set MDC on the controller thread for the log below, then capture it
        // so the StreamingResponseBody lambda (runs on a different thread) can inherit it.
        MDC.put(Constants.MDC_JOB_ID, "export-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
        log.info("Export download requested — source={}, table={}",
                request.getSourceType(), request.getTableName());
        Map<String, String> mdcSnapshot = MDC.getCopyOfContextMap();
        MDC.remove(Constants.MDC_JOB_ID);

        Path dest = outputDir.resolve(filename);

        StreamingResponseBody body = httpOut -> {
            if (mdcSnapshot != null) {
                MDC.setContextMap(mdcSnapshot);
            }
            try {
                try (OutputStream fileOut = Files.newOutputStream(dest);
                     OutputStream tee = new TeeOutputStream(httpOut, fileOut)) {
                    exportUseCase.export(request, tee);
                } catch (MigrationException e) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
                log.info("Export saved to disk — file={}, size={} bytes", dest, Files.size(dest));
            } finally {
                MDC.clear();
            }
        };

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(body);
    }

    /**
     * Writes the exported table directly to a file on the server's disk and returns
     * a small JSON response with the file path and size.
     *
     * <p>Use this endpoint instead of {@code /download} when the client (e.g. Postman)
     * would hit a response-size limit on large exports.
     *
     * @param templateFile YAML template uploaded as a multipart file
     * @return JSON with {@code filePath} and {@code fileSizeBytes}
     */
    @PostMapping(value = "/save", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Map<String, Object>>> save(
            @RequestParam("template") MultipartFile templateFile)
            throws IOException, MigrationException {

        MDC.put(Constants.MDC_JOB_ID, "export-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
        try {
            validateUpload(templateFile);
            validateTemplateSize(templateFile);

            ExportRequest request = parseRequest(templateFile);
            String filename = request.getTableName() + "_" + LocalDate.now() + ".csv";
            Path dest = outputDir.resolve(filename);

            log.info("Export save requested — source={}, table={}, dest={}",
                    request.getSourceType(), request.getTableName(), dest);

            try (OutputStream out = Files.newOutputStream(dest)) {
                exportUseCase.export(request, out);
            }

            long sizeBytes = Files.size(dest);
            log.info("Export complete — file={}, size={} bytes", dest, sizeBytes);

            Map<String, Object> data = Map.of(
                    "filePath", dest.toAbsolutePath().toString(),
                    "fileSizeBytes", sizeBytes
            );
            return ResponseEntity.ok(ApiResponse.success("Export saved successfully", data));
        } finally {
            MDC.remove(Constants.MDC_JOB_ID);
        }
    }

    private ExportRequest parseRequest(MultipartFile templateFile) throws IOException {
        try (InputStream in = templateFile.getInputStream()) {
            return YAML_MAPPER.readValue(in, ExportRequest.class);
        } catch (IOException ex) {
            throw new IllegalArgumentException(
                    Constants.YAML_PARSE_ERROR_PREFIX + ex.getMessage(), ex);
        }
    }

    private void validateUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(
                    Constants.FILE_MISSING_OR_EMPTY.formatted("template"));
        }
    }

    private void validateTemplateSize(MultipartFile file) {
        if (file.getSize() > Constants.MAX_TEMPLATE_SIZE) {
            throw new IllegalArgumentException(
                    Constants.TEMPLATE_SIZE_EXCEEDED.formatted(Constants.MAX_TEMPLATE_SIZE));
        }
    }

    /** Writes every byte to two output streams simultaneously. */
    private static final class TeeOutputStream extends OutputStream {
        private final OutputStream first;
        private final OutputStream second;

        TeeOutputStream(OutputStream first, OutputStream second) {
            this.first = first;
            this.second = second;
        }

        @Override public void write(int b) throws IOException {
            first.write(b);
            second.write(b);
        }

        @Override public void write(byte[] b, int off, int len) throws IOException {
            first.write(b, off, len);
            second.write(b, off, len);
        }

        @Override public void flush() throws IOException {
            first.flush();
            second.flush();
        }
    }
}
