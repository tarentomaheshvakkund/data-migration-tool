package com.tools.datamigration.adapter.driven.database;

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
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyIn;
import org.postgresql.copy.CopyManager;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Outbound write adapter that implements {@link DataWritePort} using the
 * PostgreSQL COPY protocol for maximum bulk-write throughput.
 *
 * <p>Strategy per operation:
 * <ul>
 *   <li><b>INSERT</b> — {@code COPY <table> FROM STDIN CSV} directly into the
 *       target table. Fastest possible path (~1M rows/min on commodity hardware).</li>
 *   <li><b>UPSERT</b> — COPY into a temporary table, then
 *       {@code INSERT … SELECT … ON CONFLICT (pk) DO UPDATE SET …}</li>
 *   <li><b>UPDATE</b> — COPY into a temporary table, then
 *       {@code UPDATE target SET col=tmp.col … FROM tmp WHERE target.pk = tmp.pk}</li>
 * </ul>
 *
 * <p>Temp table names are generated using a random UUID suffix to prevent name
 * collisions under parallel migration runs.
 *
 * <p>Registered as a Spring bean by
 * {@link com.tools.datamigration.infrastructure.config.AdapterConfig} when the
 * datasource URL contains {@code postgresql} or {@code postgres}.
 */
@Slf4j
public class PostgresDataWriteAdapter implements DataWritePort {

    private static final String COPY_NULL_SENTINEL = "";
    private static final String TEMP_TABLE_PREFIX  = "tmp_mig_";
    private static final String DQUOTE             = "\"";

    private final DataSource dataSource;
    private final FailedRowRepository failedRowRepository;

    /**
     * @param dataSource          the configured datasource injected by Spring
     * @param failedRowRepository repository for buffering rows from failing COPY batches
     */
    public PostgresDataWriteAdapter(DataSource dataSource, FailedRowRepository failedRowRepository) {
        this.dataSource          = dataSource;
        this.failedRowRepository = failedRowRepository;
    }

    @Override
    public String targetName() {
        return Constants.POSTGRES_ADAPTER_NAME;
    }

    /**
     * Executes the migration using the optimal PostgreSQL write path for the
     * requested operation.
     *
     * @param template validated migration template
     * @param source   data source providing rows in chunks
     * @return {@link MigrationResult} with row counts and elapsed time
     * @throws MigrationException on I/O or SQL failure
     */
    @Override
    public MigrationResult write(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {
        long startMs = System.currentTimeMillis();

        long affectedRows = (template.getOperation() == Operation.INSERT)
                ? executeDirectInsert(template, source)
                : executeStagedOperation(template, source);

        return buildResult(template, source.getTotalRowsRead(), affectedRows,
                System.currentTimeMillis() - startMs);
    }

    /**
     * Streams rows directly into the target table using the PostgreSQL COPY protocol —
     * the fastest write path for bulk inserts.
     */
    private long executeDirectInsert(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {
        String copySql = buildCopySql(template.getTableName(), template.getColumns());
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            return doDirectInsert(conn, copySql, source, template.getColumns(), template.getJobId());
        } catch (SQLException ex) {
            throw new MigrationException("Direct COPY failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Executes the COPY batches inside an open transaction; rolls back on any failure.
     */
    private long doDirectInsert(Connection conn, String copySql,
                                DataSourcePort source, List<ColumnDefinition> cols,
                                String jobId)
            throws MigrationException, SQLException {
        try {
            long count = copyCsvBatches(conn, copySql, source, cols, jobId);
            conn.commit();
            return count;
        } catch (MigrationException | SQLException ex) {
            rollbackQuietly(conn, ex);
            throw ex;
        }
    }

    /**
     * Stages rows into a temporary table first, then merges into the target using
     * UPSERT or UPDATE semantics. Uses a UUID-based temp table name to prevent
     * collisions under concurrent migrations.
     */
    private long executeStagedOperation(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {
        String tempTable = TEMP_TABLE_PREFIX + UUID.randomUUID().toString().replace("-", "");
        String copySql   = buildCopySql(tempTable, template.getColumns());

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            return doStagedOperation(conn, template, tempTable, copySql, source);
        } catch (SQLException ex) {
            throw new MigrationException("Staged operation failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Runs the full stage-then-merge cycle inside an open transaction.
     * Rolls back on failure; always drops the temp table in the {@code finally} block.
     */
    private long doStagedOperation(Connection conn, MigrationTemplate template,
                                   String tempTable, String copySql, DataSourcePort source)
            throws MigrationException, SQLException {
        try {
            createTempTable(conn, template, tempTable);
            long staged = copyCsvBatches(conn, copySql, source, template.getColumns(),
                    template.getJobId());
            long dupes  = deduplicateTempTable(conn, template, tempTable);
            if (dupes > 0) {
                log.info("Removed {} duplicate row(s) from staging table", dupes);
            }
            long merged = mergeFromTemp(conn, template, tempTable);
            conn.commit();
            log.info("{} — staged={}, merged={}", template.getOperation(), staged, merged);
            return merged;
        } catch (MigrationException | SQLException ex) {
            rollbackQuietly(conn, ex);
            throw ex;
        } finally {
            dropTempTable(conn, tempTable);
        }
    }

    /**
     * Streams all chunks from {@code source} into the target via the PostgreSQL COPY protocol.
     * Shared by both the INSERT path and the staged UPSERT/UPDATE path.
     *
     * <p>When a batch-level COPY failure occurs (the server rejects the stream), all rows
     * in the failing batch are recorded in {@link FailedRowRepository} before the exception
     * is propagated. The transaction is rolled back by the caller.
     *
     * @return total number of rows written successfully
     */
    private long copyCsvBatches(Connection conn, String copySql,
                                DataSourcePort source, List<ColumnDefinition> cols,
                                String jobId)
            throws MigrationException {
        long total = 0;
        try {
            CopyManager copyManager = conn.unwrap(PGConnection.class).getCopyAPI();
            List<Map<String, String>> batch;
            while (!(batch = source.nextChunk()).isEmpty()) {
                total = writeBatchAndTrackFailures(
                        copyManager, copySql, batch, cols, jobId, total);
            }
        } catch (IOException | SQLException ex) {
            throw new MigrationException("COPY protocol error: " + ex.getMessage(), ex);
        }
        return total;
    }

    private long writeBatchAndTrackFailures(CopyManager copyManager, String copySql,
                                            List<Map<String, String>> batch,
                                            List<ColumnDefinition> cols,
                                            String jobId, long totalBefore)
            throws SQLException {
        try {
            writeSingleBatch(copyManager, copySql, batch, cols);
            long newTotal = totalBefore + batch.size();
            log.debug("COPY batch flushed — batchRows={}, totalRows={}",
                    batch.size(), newTotal);
            return newTotal;
        } catch (SQLException batchEx) {
            recordBatchAsFailed(jobId, totalBefore, batch, batchEx.getMessage());
            throw batchEx;
        }
    }

    private void recordBatchAsFailed(String jobId, long totalBefore,
                                     List<Map<String, String>> batch, String error) {
        if (jobId == null) return;
        for (int i = 0; i < batch.size(); i++) {
            failedRowRepository.add(jobId,
                    new FailedRow(totalBefore + i + 1, Map.copyOf(batch.get(i)), error));
        }
    }

    /**
     * Serializes one batch of rows to CSV bytes and sends it to PostgreSQL via a
     * single COPY IN stream. Cancels the stream on error to leave the connection clean.
     */
    private void writeSingleBatch(CopyManager copyManager, String copySql,
                                  List<Map<String, String>> batch,
                                  List<ColumnDefinition> cols) throws SQLException {
        byte[] csvBytes = serializeRowsAsCsv(batch, cols);
        CopyIn copy = copyManager.copyIn(copySql);
        try {
            copy.writeToCopy(csvBytes, 0, csvBytes.length);
            copy.endCopy();
        } catch (SQLException ex) {
            if (copy.isActive()) {
                cancelCopyQuietly(copy, ex);
            }
            throw ex;
        }
    }

    /**
     * Cancels an active COPY IN stream without throwing, attaching any cancellation
     * failure as a suppressed exception so the original error is not lost.
     */
    private static void cancelCopyQuietly(CopyIn copy, Exception cause) {
        try {
            copy.cancelCopy();
        } catch (SQLException cancelEx) {
            cause.addSuppressed(cancelEx);
        }
    }

    /**
     * Creates a temporary table with all-TEXT columns for staging. Type casting
     * happens in the merge SQL — keeping temp columns as TEXT avoids parse errors
     * during the COPY phase.
     */
    private void createTempTable(Connection conn, MigrationTemplate template, String tempTable)
            throws SQLException {
        String cols = template.getColumns().stream()
                .map(col -> q(col.getTargetField()) + " TEXT")
                .collect(Collectors.joining(", "));
        String sql = "CREATE TEMP TABLE %s (%s) ON COMMIT DROP".formatted(q(tempTable), cols);
        try (Statement st = conn.createStatement()) {
            st.execute(sql);
        }
        log.debug("Temp table created — name={}", tempTable);
    }

    /**
     * Removes duplicate rows from the staging temp table, keeping only the last
     * occurrence per primary-key group (highest {@code ctid}).
     * <p>
     * This prevents "ON CONFLICT DO UPDATE command cannot affect row a second time"
     * when the source (e.g. Kafka) contains multiple messages with the same key.
     *
     * @return the number of duplicate rows deleted
     */
    private long deduplicateTempTable(Connection conn, MigrationTemplate template, String tempTable)
            throws SQLException {
        List<ColumnDefinition> pks = template.getPrimaryKeyColumns();
        if (pks.isEmpty()) {
            return 0;
        }
        String pkList = pks.stream().map(c -> q(c.getTargetField())).collect(Collectors.joining(", "));
        String sql = """
                DELETE FROM %s t
                WHERE t.ctid NOT IN (
                    SELECT MAX(s.ctid) FROM %s s
                    GROUP BY %s
                )""".formatted(q(tempTable), q(tempTable), pkList);
        try (Statement st = conn.createStatement()) {
            return st.executeUpdate(sql);
        }
    }

    /**
     * Rolls back the connection without throwing, attaching any rollback failure
     * as a suppressed exception on the original cause so nothing is silently lost.
     */
    private static void rollbackQuietly(Connection conn, Exception cause) {
        try {
            conn.rollback();
        } catch (SQLException rollbackEx) {
            cause.addSuppressed(rollbackEx);
        }
    }

    /**
     * Drops the staging temp table after the merge is complete (or on failure).
     * Errors are logged as warnings to avoid masking the real exception.
     */
    private void dropTempTable(Connection conn, String tempTable) {
        try (Statement st = conn.createStatement()) {
            st.execute("DROP TABLE IF EXISTS " + q(tempTable));
        } catch (SQLException ex) {
            log.warn("Could not drop temp table '{}' — {}", tempTable, ex.getMessage());
        }
    }

    /**
     * Executes the merge SQL (UPSERT or UPDATE) from the staging temp table
     * into the real target table.
     */
    private long mergeFromTemp(Connection conn, MigrationTemplate template, String tempTable)
            throws SQLException {
        String sql = (template.getOperation() == Operation.UPSERT)
                ? buildUpsertSql(template, tempTable)
                : buildUpdateSql(template, tempTable);
        log.debug("Merge SQL for '{}': {}", template.getOperation(), sql);
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            return ps.executeUpdate();
        }
    }

    /**
     * Builds the {@code COPY <table> (cols) FROM STDIN WITH (FORMAT csv)} statement.
     * Empty string is used as the NULL sentinel so blank CSV fields map to SQL NULL.
     */
    private String buildCopySql(String table, List<ColumnDefinition> cols) {
        String colList = cols.stream()
                .map(c -> q(c.getTargetField()))
                .collect(Collectors.joining(", "));
        return "COPY %s (%s) FROM STDIN WITH (FORMAT csv, NULL '%s')"
                .formatted(q(table), colList, COPY_NULL_SENTINEL);
    }

    /**
     * Builds {@code INSERT INTO target … SELECT … FROM tmp ON CONFLICT (pk) DO UPDATE SET …}.
     * All TEXT columns in the temp table are CAST to their declared types.
     */
    private String buildUpsertSql(MigrationTemplate template, String tempTable) {
        List<ColumnDefinition> allCols = template.getColumns();
        List<ColumnDefinition> pks     = template.getPrimaryKeyColumns();
        List<ColumnDefinition> nonPks  = template.getNonPrimaryKeyColumns();

        String colList        = toQuotedList(allCols);
        String selectCols     = allCols.stream().map(c -> castExpression(c, "t"))
                                       .collect(Collectors.joining(", "));
        String conflictTarget = toQuotedList(pks);
        String updateSet      = nonPks.stream()
                .map(c -> q(c.getTargetField()) + " = EXCLUDED." + q(c.getTargetField()))
                .collect(Collectors.joining(", "));

        return "INSERT INTO %s (%s) SELECT %s FROM %s t ON CONFLICT (%s) DO UPDATE SET %s"
                .formatted(q(template.getTableName()), colList, selectCols,
                           q(tempTable), conflictTarget, updateSet);
    }

    /**
     * Builds {@code UPDATE target SET non_pk=cast(t.non_pk) FROM tmp t WHERE target.pk = cast(t.pk)}.
     */
    private String buildUpdateSql(MigrationTemplate template, String tempTable) {
        String table  = template.getTableName();
        List<ColumnDefinition> pks    = template.getPrimaryKeyColumns();
        List<ColumnDefinition> nonPks = template.getNonPrimaryKeyColumns();

        String setClause = nonPks.stream()
                .map(c -> q(c.getTargetField()) + " = " + castExpression(c, "t"))
                .collect(Collectors.joining(", "));
        String whereClause = pks.stream()
                .map(c -> q(table) + "." + q(c.getTargetField()) + " = " + castExpression(c, "t"))
                .collect(Collectors.joining(" AND "));

        return "UPDATE %s SET %s FROM %s t WHERE %s"
                .formatted(q(table), setClause, q(tempTable), whereClause);
    }

    /**
     * Generates a PostgreSQL CAST expression from a TEXT temp-table column to the
     * column's declared type (e.g. {@code t."wid"::uuid}).
     */
    private String castExpression(ColumnDefinition col, String alias) {
        String ref = alias + "." + q(col.getTargetField());
        return switch (col.getType()) {
            case UUID      -> ref + "::uuid";
            case INTEGER   -> ref + "::integer";
            case LONG      -> ref + "::bigint";
            case DOUBLE    -> ref + "::double precision";
            case BOOLEAN   -> ref + "::boolean";
            case TIMESTAMP -> ref + "::timestamptz";
            case DATE      -> ref + "::date";
            case JSON      -> ref + "::jsonb";
            default        -> ref;
        };
    }

    private String toQuotedList(List<ColumnDefinition> cols) {
        return cols.stream().map(c -> q(c.getTargetField())).collect(Collectors.joining(", "));
    }

    /**
     * Wraps a pre-validated SQL identifier in double quotes for safe SQL embedding.
     */
    private static String q(String identifier) {
        return DQUOTE + identifier + DQUOTE;
    }

    /**
     * Serializes a batch of row maps into UTF-8 CSV bytes suitable for
     * PostgreSQL COPY FROM STDIN. Null values are written as empty fields.
     * Values containing commas, double-quotes, or newlines are quoted per RFC 4180.
     */
    private byte[] serializeRowsAsCsv(List<Map<String, String>> rows, List<ColumnDefinition> cols) {
        StringBuilder sb = new StringBuilder(rows.size() * cols.size() * 16);
        for (Map<String, String> row : rows) {
            StringJoiner line = new StringJoiner(",");
            for (ColumnDefinition col : cols) {
                String val = row.get(col.getSourceField());
                line.add(val == null ? "" : csvQuote(val));
            }
            sb.append(line).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Applies RFC 4180 CSV quoting only when necessary (value contains comma, quote,
     * or newline). Embedded double-quotes are escaped by doubling them.
     */
    private String csvQuote(String value) {
        if (value.contains(",") || value.contains(DQUOTE) || value.contains("\n")) {
            return DQUOTE + value.replace(DQUOTE, DQUOTE + DQUOTE) + DQUOTE;
        }
        return value;
    }

    private MigrationResult buildResult(MigrationTemplate template, long totalRows,
                                        long affectedRows, long elapsedMs) {
        boolean isUpdate = template.getOperation() == Operation.UPDATE;
        long rowsFailed  = totalRows - affectedRows;
        return MigrationResult.of(
                template.getTableName(),
                template.getOperation().name(),
                totalRows,
                isUpdate ? 0 : affectedRows,
                isUpdate ? affectedRows : 0,
                rowsFailed,
                elapsedMs);
    }
}
