package com.tools.datamigration.adapter.driven.cassandra;

import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.CqlSessionBuilder;
import com.datastax.oss.driver.api.core.cql.BoundStatement;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import com.datastax.oss.driver.api.core.cql.ResultSet;
import com.datastax.oss.driver.api.core.cql.Row;
import com.datastax.oss.driver.api.core.config.DefaultDriverOption;
import com.datastax.oss.driver.api.core.config.DriverConfigLoader;
import com.datastax.oss.driver.api.core.metadata.schema.TableMetadata;
import com.tools.datamigration.core.domain.CassandraConfig;
import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.ExportSourceType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.port.driven.TableReaderPort;
import com.tools.datamigration.infrastructure.config.CassandraProperties;
import com.tools.datamigration.core.util.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Export adapter that scans a Cassandra table by splitting the full Murmur3 token ring
 * into equal-sized token ranges and querying each with:
 * <pre>SELECT cols FROM table WHERE token(pk) &gt;= ? AND token(pk) &lt;= ?</pre>
 *
 * <p>This is production-safe: no {@code ALLOW FILTERING}, no full-ring paging that
 * triggers tombstone warnings. Each range is individually pageable via {@code batchSize}.
 */
@Slf4j
public class CassandraTableReaderAdapter implements TableReaderPort {

    private final CassandraProperties defaults;

    public CassandraTableReaderAdapter(CassandraProperties defaults) {
        this.defaults = defaults;
    }

    @Override
    public ExportSourceType sourceType() {
        return ExportSourceType.CASSANDRA;
    }

    @Override
    public void exportToCsv(ExportRequest request, OutputStream out)
            throws IOException, MigrationException {

        CassandraConfig config = request.getCassandra();
        String keyspace = config.getKeyspace();
        String table = request.getTableName();
        String qualifiedTable = keyspace + "." + table;

        try (CqlSession session = buildSession(config)) {

            // Resolve partition-key columns from schema — drives token() expression
            String tokenExpr = resolveTokenExpr(session, keyspace, table);

            // Resolve column list and CSV headers from schema (avoids SELECT * ambiguity)
            List<String> headers = resolveHeaders(session, keyspace, table, request.getColumns());
            String colList = String.join(", ", headers);

            String cql = "SELECT %s FROM %s WHERE %s >= ? AND %s <= ?"
                    .formatted(colList, qualifiedTable, tokenExpr, tokenExpr);
            log.debug("Cassandra export CQL: {}", cql);

            PreparedStatement ps = session.prepare(cql);
            List<long[]> ranges = buildTokenRanges(request.getTokenRangeSplits());

            CSVFormat format = CSVFormat.DEFAULT.builder()
                    .setHeader(headers.toArray(String[]::new))
                    .build();

            long rowCount = 0;
            try (OutputStreamWriter writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
                 CSVPrinter printer = new CSVPrinter(writer, format)) {

                for (long[] range : ranges) {
                    BoundStatement bound = ps.bind(range[0], range[1]);
                    ResultSet rs = session.execute(bound);

                    for (Row row : rs) {
                        Object[] values = headers.stream()
                                .map(h -> {
                                    Object v = row.getObject(h);
                                    return v != null ? v.toString() : "";
                                })
                                .toArray();
                        printer.printRecord(values);
                        rowCount++;

                        if (rowCount % Constants.PROGRESS_LOG_INTERVAL == 0) {
                            log.info("Cassandra export progress — table={}, rows={}", qualifiedTable, rowCount);
                        }
                    }
                }
                printer.flush();
            }

            log.info("Cassandra export done — table={}, rows={}", qualifiedTable, rowCount);

        } catch (Exception e) {
            if (e instanceof IOException ioEx) throw ioEx;
            throw new MigrationException(
                    "Cassandra export failed for table '%s': %s"
                            .formatted(qualifiedTable, e.getMessage()), e);
        }
    }

    /**
     * Derives {@code token(col1, col2, ...)} from the table's partition key metadata.
     * This is the only correct way to query token ranges without ALLOW FILTERING.
     */
    private String resolveTokenExpr(CqlSession session, String keyspace, String table) {
        TableMetadata tm = session.getMetadata()
                .getKeyspace(keyspace)
                .flatMap(ks -> ks.getTable(table))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Table '%s.%s' not found in Cassandra metadata".formatted(keyspace, table)));

        String pkCols = tm.getPartitionKey().stream()
                .map(col -> col.getName().asInternal())
                .collect(Collectors.joining(", "));
        return "token(" + pkCols + ")";
    }

    /**
     * Returns the column list to SELECT. If the caller specified columns, use those;
     * otherwise derive all column names from schema metadata (avoids SELECT * so
     * header order is deterministic).
     */
    private List<String> resolveHeaders(CqlSession session, String keyspace, String table,
                                        List<String> requestedColumns) {
        if (!requestedColumns.isEmpty()) {
            return requestedColumns;
        }
        return session.getMetadata()
                .getKeyspace(keyspace)
                .flatMap(ks -> ks.getTable(table))
                .map(tm -> tm.getColumns().keySet().stream()
                        .map(CqlIdentifier::asInternal)
                        .toList())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Table '%s.%s' not found in Cassandra metadata".formatted(keyspace, table)));
    }

    /**
     * Splits the full Murmur3 token ring {@code [Long.MIN_VALUE, Long.MAX_VALUE]}
     * into {@code splits} equal-sized ranges.
     */
    private List<long[]> buildTokenRanges(int splits) {
        BigInteger min = BigInteger.valueOf(Long.MIN_VALUE);
        BigInteger max = BigInteger.valueOf(Long.MAX_VALUE);
        BigInteger step = max.subtract(min).divide(BigInteger.valueOf(splits));

        List<long[]> ranges = new ArrayList<>(splits);
        for (int i = 0; i < splits; i++) {
            long start = min.add(step.multiply(BigInteger.valueOf(i))).longValue();
            long end = (i == splits - 1)
                    ? Long.MAX_VALUE
                    : min.add(step.multiply(BigInteger.valueOf(i + 1L))).longValue() - 1L;
            ranges.add(new long[]{start, end});
        }
        return ranges;
    }

    private CqlSession buildSession(CassandraConfig config) {
        CqlSessionBuilder builder = CqlSession.builder()
                .withLocalDatacenter(config.getLocalDatacenter() != null
                        ? config.getLocalDatacenter() : defaults.getLocalDatacenter());

        List<String> contactPoints = (config.getContactPoints() != null && !config.getContactPoints().isEmpty())
                ? config.getContactPoints() : defaults.getContactPoints();

        for (String cp : contactPoints) {
            String[] parts = cp.split(":");
            String host = parts[0];
            int port = parts.length > 1 ? Integer.parseInt(parts[1]) : 9042;
            builder.addContactPoint(new InetSocketAddress(host, port));
        }

        String username = config.getUsername() != null ? config.getUsername() : defaults.getUsername();
        String password = config.getPassword() != null ? config.getPassword() : defaults.getPassword();
        if (username != null && password != null) {
            builder.withAuthCredentials(username, password);
        }

        builder.withConfigLoader(DriverConfigLoader.programmaticBuilder()
                .withDuration(DefaultDriverOption.REQUEST_TIMEOUT, Duration.ofSeconds(120))
                .build());

        return builder.build();
    }
}
