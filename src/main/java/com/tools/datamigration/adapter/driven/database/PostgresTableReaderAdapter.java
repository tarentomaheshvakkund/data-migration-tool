package com.tools.datamigration.adapter.driven.database;

import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.ExportSourceType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.port.driven.TableReaderPort;
import com.tools.datamigration.core.util.SqlIdentifierUtil;
import lombok.extern.slf4j.Slf4j;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.OutputStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.stream.Collectors;

/**
 * Export adapter that uses the PostgreSQL {@code COPY … TO STDOUT WITH (FORMAT CSV, HEADER true)}
 * protocol for maximum throughput — typically 500k–1M rows/min with no server-side buffering.
 *
 * <p>The entire result is streamed directly into the HTTP response body without
 * loading any rows into JVM heap.
 */
@Slf4j
public class PostgresTableReaderAdapter implements TableReaderPort {

    private final DataSource dataSource;

    public PostgresTableReaderAdapter(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public ExportSourceType sourceType() {
        return ExportSourceType.POSTGRESQL;
    }

    @Override
    public void exportToCsv(ExportRequest request, OutputStream out)
            throws IOException, MigrationException {

        String copySql = buildCopySql(request);
        log.debug("PostgreSQL export CQL: {}", copySql);

        try (Connection conn = dataSource.getConnection()) {
            CopyManager cm = conn.unwrap(PGConnection.class).getCopyAPI();
            long rows = cm.copyOut(copySql, out);
            log.info("PostgreSQL export done — table={}, rows={}", request.getTableName(), rows);
        } catch (SQLException e) {
            throw new MigrationException(
                    "PostgreSQL export failed for table '%s': %s"
                            .formatted(request.getTableName(), e.getMessage()), e);
        }
    }

    /**
     * Builds a {@code COPY … TO STDOUT} statement. If specific columns are requested,
     * uses the column-list form; otherwise exports all columns.
     */
    private String buildCopySql(ExportRequest request) {
        String table = q(validated(request.getTableName(), "tableName"));

        if (request.getColumns().isEmpty()) {
            return "COPY %s TO STDOUT WITH (FORMAT CSV, HEADER true)".formatted(table);
        }

        String cols = request.getColumns().stream()
                .map(c -> q(validated(c, "column")))
                .collect(Collectors.joining(", "));
        return "COPY %s (%s) TO STDOUT WITH (FORMAT CSV, HEADER true)".formatted(table, cols);
    }

    private static String validated(String name, String context) {
        SqlIdentifierUtil.validate(name, context);
        return name;
    }

    private static String q(String identifier) {
        return "\"" + identifier + "\"";
    }
}
