package com.tools.datamigration.adapter.driven.cassandra;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.CqlSessionBuilder;
import com.datastax.oss.driver.api.core.DriverException;
import com.datastax.oss.driver.api.core.cql.BoundStatement;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import com.datastax.oss.driver.api.core.config.DefaultDriverOption;
import com.datastax.oss.driver.api.core.config.DriverConfigLoader;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.core.domain.CassandraConfig;
import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.FailedRow;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.DataWritePort;
import com.tools.datamigration.core.port.driven.FailedRowRepository;
import com.tools.datamigration.core.util.Constants;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * {@link DataWritePort} for Apache Cassandra.
 * Executes CQL prepared statements with a bounded async inflight window,
 * supporting INSERT, UPSERT, and UPDATE operations.
 * Each migration job opens and closes its own {@link CqlSession}.
 */
@Slf4j
public class CassandraDataWriteAdapter implements DataWritePort {

    private static final int DEFAULT_CASSANDRA_PORT = 9042;
    private static final TypeReference<List<String>> STRING_LIST_REF = new TypeReference<>() {};

    private final int maxInflight;
    private final int requestTimeoutSeconds;
    private final ObjectMapper mapper;
    private final FailedRowRepository failedRowRepository;

    public CassandraDataWriteAdapter(int maxInflight, int requestTimeoutSeconds,
                                     ObjectMapper mapper,
                                     FailedRowRepository failedRowRepository) {
        this.maxInflight           = maxInflight;
        this.requestTimeoutSeconds = requestTimeoutSeconds;
        this.mapper                = mapper;
        this.failedRowRepository   = failedRowRepository;
    }

    @Override
    public String targetName() {
        return Constants.CASSANDRA_ADAPTER_NAME;
    }

    /**
     * Streams rows from {@code source} in chunks and writes them to Cassandra using
     * async CQL execution with a bounded inflight window.
     */
    @Override
    public MigrationResult write(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {
        CassandraConfig config = template.getCassandra();
        String qualifiedTable = config.getKeyspace() + "." + template.getTableName();

        log.info(Constants.CASSANDRA_WRITE_STARTING,
                qualifiedTable, template.getOperation(), template.getBatchSize());

        Instant start = Instant.now();
        long totalRows = 0;
        long affected = 0;
        String jobId = template.getJobId();

        try (CqlSession session = buildSession(config)) {
            String cql = buildCql(template, config.getKeyspace());
            log.debug(Constants.CASSANDRA_CQL_PREPARED, cql);
            PreparedStatement prepared = session.prepare(cql);

            List<Map<String, String>> batch;
            while (!(batch = source.nextChunk()).isEmpty()) {
                affected += executeBatch(session, prepared, template.getColumns(), batch,
                        jobId, totalRows);
                totalRows += batch.size();
                if (totalRows % Constants.PROGRESS_LOG_INTERVAL == 0) {
                    log.info(Constants.CASSANDRA_PROGRESS, qualifiedTable, totalRows);
                }
            }
        } catch (IOException | DriverException ex) {
            throw new MigrationException(
                    Constants.CASSANDRA_MIGRATION_FAILED.formatted(qualifiedTable, ex.getMessage()), ex);
        }

        long elapsedMs = Duration.between(start, Instant.now()).toMillis();
        boolean isUpdate = template.getOperation() == Operation.UPDATE;
        long rowsFailed = totalRows - affected;

        log.info(Constants.CASSANDRA_MIGRATION_COMPLETE,
                qualifiedTable, template.getOperation(), totalRows, affected, elapsedMs);

        return MigrationResult.of(
                qualifiedTable,
                template.getOperation().name(),
                totalRows,
                isUpdate ? 0 : affected,
                isUpdate ? affected : 0,
                rowsFailed,
                elapsedMs);
    }

    /**
     * Builds a {@link CqlSession} from the given config, wiring contact points,
     * optional auth credentials, and the per-request timeout.
     * Protected to allow test subclasses to inject a mock session.
     */
    protected CqlSession buildSession(CassandraConfig config) {
        CqlSessionBuilder builder = CqlSession.builder()
                .withLocalDatacenter(config.getLocalDatacenter());

        config.getContactPoints().stream()
                .map(this::parseContactPoint)
                .forEach(builder::addContactPoint);

        if (config.getUsername() != null && config.getPassword() != null) {
            builder.withAuthCredentials(config.getUsername(), config.getPassword());
        }

        builder.withConfigLoader(DriverConfigLoader.programmaticBuilder()
                .withDuration(DefaultDriverOption.REQUEST_TIMEOUT,
                        Duration.ofSeconds(requestTimeoutSeconds))
                .build());

        return builder.build();
    }

    /**
     * Parses a {@code "host:port"} contact point string into an {@link InetSocketAddress}.
     * Falls back to {@link #DEFAULT_CASSANDRA_PORT} when no port is specified.
     */
    private InetSocketAddress parseContactPoint(String contactPoint) {
        String[] parts = contactPoint.split(":", 2);
        int port = parts.length > 1 ? Integer.parseInt(parts[1]) : DEFAULT_CASSANDRA_PORT;
        return new InetSocketAddress(parts[0], port);
    }

    /** Dispatches to the INSERT or UPDATE CQL builder based on the template operation. */
    private String buildCql(MigrationTemplate template, String keyspace) {
        return switch (template.getOperation()) {
            case INSERT, UPSERT -> buildInsertCql(template, keyspace);
            case UPDATE         -> buildUpdateCql(template, keyspace);
        };
    }

    /** Builds an {@code INSERT INTO keyspace.table (cols) VALUES (?, ...)} CQL statement. */
    private String buildInsertCql(MigrationTemplate template, String keyspace) {
        List<ColumnDefinition> columns = template.getColumns();
        String cols = columns.stream()
                .map(ColumnDefinition::getTargetField)
                .collect(Collectors.joining(", "));
        String placeholders = String.join(", ", Collections.nCopies(columns.size(), "?"));
        return Constants.CQL_INSERT.formatted(keyspace, template.getTableName(), cols, placeholders);
    }

    /** Builds an {@code UPDATE keyspace.table SET col=? WHERE pk=?} CQL statement. */
    private String buildUpdateCql(MigrationTemplate template, String keyspace) {
        String setClause = template.getNonPrimaryKeyColumns().stream()
                .map(c -> c.getTargetField() + " = ?")
                .collect(Collectors.joining(", "));
        String whereClause = template.getPrimaryKeyColumns().stream()
                .map(c -> c.getTargetField() + " = ?")
                .collect(Collectors.joining(" AND "));
        return Constants.CQL_UPDATE.formatted(keyspace, template.getTableName(), setClause, whereClause);
    }

    private long executeBatch(CqlSession session, PreparedStatement prepared,
                              List<ColumnDefinition> columns, List<Map<String, String>> rows,
                              String jobId, long rowIndexBase) {
        List<CompletableFuture<Void>> inflight = new ArrayList<>(Math.min(rows.size(), maxInflight));
        long localIdx = 0;

        for (Map<String, String> row : rows) {
            final long rowIndex = rowIndexBase + localIdx++ + 1;
            BoundStatement bound;
            try {
                bound = bindRow(prepared, columns, row);
            } catch (Exception bindEx) {
                recordFailedRow(jobId, rowIndex, row, bindEx.getMessage());
                continue;
            }

            final Map<String, String> capturedRow = row;
            CompletableFuture<Void> future = session.executeAsync(bound)
                    .toCompletableFuture()
                    .thenAccept(r -> {})
                    .exceptionally(ex -> {
                        recordFailedRow(jobId, rowIndex, capturedRow, ex.getMessage());
                        return null;
                    });

            inflight.add(future);
            if (inflight.size() >= maxInflight) {
                awaitAll(inflight);
                inflight.clear();
            }
        }

        awaitAll(inflight);
        return localIdx; // rows considered for async submission (binding failures excluded)
    }

    private void recordFailedRow(String jobId, long rowIndex,
                                 Map<String, String> sourceData, String error) {
        if (jobId != null) {
            failedRowRepository.add(jobId, new FailedRow(rowIndex, Map.copyOf(sourceData), error));
        }
    }

    /**
     * Binds a single row's values to the prepared statement, converting each
     * raw string to its declared Cassandra type via {@link #convertValue}.
     */
    private BoundStatement bindRow(PreparedStatement prepared,
                                   List<ColumnDefinition> columns,
                                   Map<String, String> row) {
        Object[] values = new Object[columns.size()];
        for (int i = 0; i < columns.size(); i++) {
            ColumnDefinition col = columns.get(i);
            values[i] = convertValue(row.get(col.getSourceField()), col);
        }
        return prepared.bind(values);
    }

    /** Blocks until all futures complete; no-op if the list is empty. */
    private void awaitAll(List<CompletableFuture<Void>> futures) {
        if (!futures.isEmpty()) {
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        }
    }

    /**
     * Converts a raw string value to the appropriate Java type for CQL binding.
     * Returns {@code null} for blank or null input, preserving Cassandra null semantics.
     * Protected to allow direct testing of type-conversion logic.
     */
    protected Object convertValue(String raw, ColumnDefinition col) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (col.getType()) {
            case UUID      -> UUID.fromString(raw.trim());
            case INTEGER   -> Integer.parseInt(raw.trim());
            case LONG      -> Long.parseLong(raw.trim());
            case DOUBLE    -> Double.parseDouble(raw.trim());
            case BOOLEAN   -> parseBoolean(raw.trim());
            case TIMESTAMP -> parseTimestamp(raw.trim());
            case DATE      -> LocalDate.parse(raw.trim());
            case LIST      -> parseJsonStringList(raw);
            case SET       -> parseJsonStringSet(raw);
            default        -> raw;
        };
    }

    /**
     * Deserializes a JSON array string to a {@link List} for Cassandra LIST columns.
     *
     * @throws IllegalArgumentException if the value is not a valid JSON array
     */
    private List<String> parseJsonStringList(String raw) {
        try {
            return mapper.readValue(raw, STRING_LIST_REF);
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    "Cannot parse LIST value '%s': not a valid JSON array".formatted(raw), e);
        }
    }

    /**
     * Deserializes a JSON array string to a {@link Set} for Cassandra SET columns.
     * Uses {@link LinkedHashSet} to preserve source insertion order.
     */
    private Set<String> parseJsonStringSet(String raw) {
        return new LinkedHashSet<>(parseJsonStringList(raw));
    }

    /**
     * Parses a timestamp string, trying three formats in order:
     * ISO-8601 with timezone, local datetime (UTC assumed), and epoch-millis.
     * All parse failures are attached as suppressed exceptions for diagnostics.
     */
    private Instant parseTimestamp(String raw) {
        List<Exception> suppressed = new ArrayList<>();

        try { return Instant.parse(raw); }
        catch (DateTimeParseException e) { suppressed.add(e); }

        try { return LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC); }
        catch (DateTimeParseException e) { suppressed.add(e); }

        try { return Instant.ofEpochMilli(Long.parseLong(raw)); }
        catch (NumberFormatException e) { suppressed.add(e); }

        IllegalArgumentException ex = new IllegalArgumentException(
                Constants.TIMESTAMP_PARSE_ERROR.formatted(raw));
        suppressed.forEach(ex::addSuppressed);
        throw ex;
    }

    /** Treats {@code "true"}, {@code "1"}, and {@code "yes"} (case-insensitive) as {@code true}. */
    private boolean parseBoolean(String raw) {
        return "true".equalsIgnoreCase(raw) || "1".equals(raw) || "yes".equalsIgnoreCase(raw);
    }
}
