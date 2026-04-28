package com.tools.datamigration.adapter.driven.database;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.DataWritePort;
import com.tools.datamigration.core.util.Constants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Outbound write adapter implementing {@link DataWritePort} using standard JDBC
 * batch updates. This is the fallback for any database not covered by a more
 * optimised adapter (MySQL, Oracle, MSSQL, H2, etc.).
 *
 * <p>Strategy:
 * <ul>
 *   <li><b>INSERT</b> — {@code INSERT INTO table (cols) VALUES (?, …)}</li>
 *   <li><b>UPSERT</b> — {@code INSERT … ON CONFLICT … DO UPDATE SET …}
 *       (PostgreSQL/H2 syntax — override for other databases)</li>
 *   <li><b>UPDATE</b> — {@code UPDATE table SET col=? … WHERE pk=?}</li>
 * </ul>
 *
 * <p>Registered as a Spring bean by
 * {@link com.tools.datamigration.infrastructure.config.AdapterConfig} when the
 * datasource is not PostgreSQL.
 */
@Slf4j
public class JdbcDataWriteAdapter implements DataWritePort {

    private static final String DQUOTE = "\"";
    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    private final JdbcTemplate jdbcTemplate;

    /**
     * @param dataSource the configured datasource injected by Spring
     */
    public JdbcDataWriteAdapter(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Override
    public String targetName() {
        return Constants.JDBC_ADAPTER_NAME;
    }

    /**
     * Executes the migration using JDBC batch updates.
     *
     * @param template validated migration template
     * @param source   data source providing rows in chunks
     * @return {@link MigrationResult} with row counts and elapsed time
     * @throws MigrationException on SQL or I/O failure
     */
    @Override
    public MigrationResult write(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {
        long startMs   = System.currentTimeMillis();
        long totalRows = 0;
        long affected  = 0;

        String sql = buildSql(template);
        log.debug("Generic JDBC SQL — op={}, sql={}", template.getOperation(), sql);

        try {
            List<Map<String, String>> batch;
            while (!(batch = source.nextChunk()).isEmpty()) {
                affected  += executeBatch(sql, template, batch);
                totalRows += batch.size();
                log.debug("Batch committed — batchRows={}, totalRows={}", batch.size(), totalRows);
            }
        } catch (IOException | DataAccessException ex) {
            throw new MigrationException(
                    "JDBC batch migration failed for table '%s': %s"
                            .formatted(template.getTableName(), ex.getMessage()), ex);
        }

        long elapsedMs = System.currentTimeMillis() - startMs;
        boolean isUpdate = template.getOperation() == Operation.UPDATE;

        log.info("Migration complete — table={}, op={}, rows={}, affected={}, ms={}",
                template.getTableName(), template.getOperation(), totalRows, affected, elapsedMs);

        return MigrationResult.of(
                template.getTableName(),
                template.getOperation().name(),
                totalRows,
                isUpdate ? 0 : affected,
                isUpdate ? affected : 0,
                0,
                elapsedMs);
    }

    private String buildSql(MigrationTemplate template) {
        return switch (template.getOperation()) {
            case INSERT -> buildInsertSql(template);
            case UPSERT -> buildUpsertSql(template);
            case UPDATE -> buildUpdateSql(template);
        };
    }

    private String buildInsertSql(MigrationTemplate template) {
        List<ColumnDefinition> columns = template.getColumns();
        String cols   = columns.stream()
                .map(c -> q(c.getTargetField()))
                .collect(Collectors.joining(", "));
        String params = String.join(", ", Collections.nCopies(columns.size(), "?"));
        return "INSERT INTO %s (%s) VALUES (%s)".formatted(q(template.getTableName()), cols, params);
    }

    private String buildUpsertSql(MigrationTemplate template) {
        String insert = buildInsertSql(template);
        String pkCols = template.getPrimaryKeyColumns().stream()
                .map(c -> q(c.getTargetField()))
                .collect(Collectors.joining(", "));
        String setSql = template.getNonPrimaryKeyColumns().stream()
                .map(c -> q(c.getTargetField()) + " = EXCLUDED." + q(c.getTargetField()))
                .collect(Collectors.joining(", "));
        return "%s ON CONFLICT (%s) DO UPDATE SET %s".formatted(insert, pkCols, setSql);
    }

    private String buildUpdateSql(MigrationTemplate template) {
        List<ColumnDefinition> nonPks = template.getNonPrimaryKeyColumns();
        List<ColumnDefinition> pks    = template.getPrimaryKeyColumns();

        String setSql   = nonPks.stream()
                .map(c -> q(c.getTargetField()) + " = ?")
                .collect(Collectors.joining(", "));
        String whereSql = pks.stream()
                .map(c -> q(c.getTargetField()) + " = ?")
                .collect(Collectors.joining(" AND "));

        return "UPDATE %s SET %s WHERE %s".formatted(q(template.getTableName()), setSql, whereSql);
    }

    private int executeBatch(String sql, MigrationTemplate template,
                             List<Map<String, String>> rows) {
        List<ColumnDefinition> orderedCols = (template.getOperation() == Operation.UPDATE)
                ? Stream.concat(
                        template.getNonPrimaryKeyColumns().stream(),
                        template.getPrimaryKeyColumns().stream()).toList()
                : template.getColumns();

        List<Object[]> params = new ArrayList<>(rows.size());
        for (Map<String, String> row : rows) {
            Object[] args = new Object[orderedCols.size()];
            for (int i = 0; i < orderedCols.size(); i++) {
                ColumnDefinition col = orderedCols.get(i);
                args[i] = convertValue(row.get(col.getSourceField()), col);
            }
            params.add(args);
        }

        int[] counts = jdbcTemplate.batchUpdate(sql, params);
        int total = 0;
        for (int c : counts) {
            total += Math.max(c, 0);
        }
        return total;
    }

    private Object convertValue(String raw, ColumnDefinition col) {
        if (raw == null || raw.isBlank()) {
            return col.isNullable() ? null : defaultValue(col.getType());
        }
        return switch (col.getType()) {
            case UUID      -> raw;
            case INTEGER   -> Integer.parseInt(raw.trim());
            case LONG      -> Long.parseLong(raw.trim());
            case DOUBLE    -> Double.parseDouble(raw.trim());
            case BOOLEAN   -> parseBoolean(raw.trim());
            case TIMESTAMP -> parseTimestamp(raw.trim());
            case DATE      -> Date.valueOf(LocalDate.parse(raw.trim(), ISO_DATE));
            default        -> raw;
        };
    }

    private Object defaultValue(ColumnType type) {
        return switch (type) {
            case INTEGER -> 0;
            case LONG    -> 0L;
            case DOUBLE  -> 0.0;
            case BOOLEAN -> false;
            default      -> "";
        };
    }

    /**
     * Parses a timestamp raw string as ISO-8601 first; falls back to epoch-millis.
     *
     * @throws IllegalArgumentException if the value cannot be parsed by either strategy
     */
    private Timestamp parseTimestamp(String raw) {
        List<Exception> suppressed = new ArrayList<>();
        // 1. Full ISO-8601 with timezone: 2025-03-09T10:35:33Z
        try { return Timestamp.from(Instant.parse(raw)); }
        catch (DateTimeParseException e) { suppressed.add(e); }
        // 2. Local datetime without timezone: 2025-03-09T10:35:33
        try { return Timestamp.from(LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC)); }
        catch (DateTimeParseException e) { suppressed.add(e); }
        // 3. Epoch-millis: 1741516533000
        try { return Timestamp.from(Instant.ofEpochMilli(Long.parseLong(raw))); }
        catch (NumberFormatException e) { suppressed.add(e); }

        IllegalArgumentException ex = new IllegalArgumentException(
                Constants.TIMESTAMP_PARSE_ERROR.formatted(raw));
        suppressed.forEach(ex::addSuppressed);
        throw ex;
    }

    private boolean parseBoolean(String raw) {
        return "true".equalsIgnoreCase(raw) || "1".equals(raw) || "yes".equalsIgnoreCase(raw);
    }

    /**
     * Wraps a pre-validated SQL identifier in double quotes for safe SQL embedding.
     */
    private static String q(String identifier) {
        return DQUOTE + identifier + DQUOTE;
    }
}
