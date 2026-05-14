package com.tools.datamigration.adapter.driven.database;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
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
    private final FailedRowRepository failedRowRepository;

    /**
     * @param dataSource          the configured datasource injected by Spring
     * @param failedRowRepository repository for buffering per-row write failures
     */
    public JdbcDataWriteAdapter(DataSource dataSource, FailedRowRepository failedRowRepository) {
        this.jdbcTemplate       = new JdbcTemplate(dataSource);
        this.failedRowRepository = failedRowRepository;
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
        long failed    = 0;

        String sql = buildSql(template);
        log.debug("Generic JDBC SQL — op={}, sql={}", template.getOperation(), sql);

        try {
            List<Map<String, String>> batch;
            while (!(batch = source.nextChunk()).isEmpty()) {
                int[] result = executeBatch(sql, template, batch, totalRows);
                affected  += result[0];
                failed    += result[1];
                totalRows += batch.size();
                log.debug("Batch committed — batchRows={}, succeeded={}, failed={}, totalRows={}",
                        batch.size(), result[0], result[1], totalRows);
            }
        } catch (IOException ex) {
            throw new MigrationException(
                    "JDBC batch migration failed for table '%s': %s"
                            .formatted(template.getTableName(), ex.getMessage()), ex);
        }

        long elapsedMs = System.currentTimeMillis() - startMs;
        boolean isUpdate = template.getOperation() == Operation.UPDATE;

        log.info("Migration complete — table={}, op={}, rows={}, affected={}, failed={}, ms={}",
                template.getTableName(), template.getOperation(), totalRows, affected, failed, elapsedMs);

        return MigrationResult.of(
                template.getTableName(),
                template.getOperation().name(),
                totalRows,
                isUpdate ? 0 : affected,
                isUpdate ? affected : 0,
                failed,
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

    private int[] executeBatch(String sql, MigrationTemplate template,
                               List<Map<String, String>> rows, long rowIndexBase) {
        List<ColumnDefinition> orderedCols = (template.getOperation() == Operation.UPDATE)
                ? Stream.concat(
                        template.getNonPrimaryKeyColumns().stream(),
                        template.getPrimaryKeyColumns().stream()).toList()
                : template.getColumns();

        record IndexedRow(long globalIndex, Map<String, String> sourceData, List<Object> sqlParams) {}
        List<IndexedRow> validRows = new ArrayList<>(rows.size());
        int conversionFailed = 0;

        for (int i = 0; i < rows.size(); i++) {
            Map<String, String> row = rows.get(i);
            long rowIndex = rowIndexBase + i + 1;
            try {
                List<Object> args = new ArrayList<>(orderedCols.size());
                for (ColumnDefinition col : orderedCols) {
                    args.add(convertValue(row.get(col.getSourceField()), col));
                }
                validRows.add(new IndexedRow(rowIndex, row, args));
            } catch (Exception ex) {
                conversionFailed++;
                recordFailedRow(template.getJobId(), rowIndex, row, ex.getMessage());
            }
        }

        if (validRows.isEmpty()) {
            return new int[]{0, conversionFailed};
        }

        List<Object[]> paramList = validRows.stream()
                .map(r -> r.sqlParams().toArray())
                .toList();
        try {
            int[] counts = jdbcTemplate.batchUpdate(sql, paramList);
            int total = 0;
            for (int c : counts) total += Math.max(c, 0);
            return new int[]{total, conversionFailed};
        } catch (DataAccessException batchEx) {
            log.warn("Batch failed — falling back to individual inserts for {} rows: {}",
                    validRows.size(), batchEx.getMessage());
            int succeeded = 0;
            int sqlFailed = 0;
            for (IndexedRow item : validRows) {
                try {
                    jdbcTemplate.update(sql, item.sqlParams().toArray());
                    succeeded++;
                } catch (DataAccessException rowEx) {
                    sqlFailed++;
                    recordFailedRow(template.getJobId(), item.globalIndex(),
                            item.sourceData(), rowEx.getMostSpecificCause().getMessage());
                }
            }
            return new int[]{succeeded, conversionFailed + sqlFailed};
        }
    }

    private void recordFailedRow(String jobId, long rowIndex,
                                 Map<String, String> sourceData, String error) {
        if (jobId != null) {
            failedRowRepository.add(jobId, new FailedRow(rowIndex, Map.copyOf(sourceData), error));
        }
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
