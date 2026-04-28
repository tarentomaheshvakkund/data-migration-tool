package com.tools.datamigration.core.domain;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * Domain object parsed from an export YAML template.
 *
 * <p>Example YAML (PostgreSQL):
 * <pre>
 * sourceType: POSTGRESQL
 * tableName: records
 * batchSize: 50000
 * columns:            # optional — omit to export all columns
 *   - id
 *   - name
 *   - email
 * </pre>
 *
 * <p>Example YAML (Cassandra):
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
@Getter
@Setter
public class ExportRequest {

    /** Database type to export from. Defaults to POSTGRESQL. */
    private ExportSourceType sourceType = ExportSourceType.POSTGRESQL;

    /** Table (or keyspace.table for Cassandra) to export. Required. */
    private String tableName;

    /**
     * Number of rows to fetch per page (Cassandra) or JDBC fetch batch.
     * PostgreSQL COPY ignores this — it always streams. Default: 50 000.
     */
    private int batchSize = 50_000;

    /**
     * Specific columns to export. Leave empty to export all columns (SELECT *).
     * For PostgreSQL this maps to COPY tablename (col1, col2) TO STDOUT …
     */
    private List<String> columns = new ArrayList<>();

    /** Required when sourceType = CASSANDRA. */
    private CassandraConfig cassandra;

    /**
     * Number of token-range splits for a full Cassandra table scan.
     * The ring [-2^63, 2^63) is divided into this many equal slices, each queried
     * with {@code WHERE token(pk) >= ? AND token(pk) <= ?} — no ALLOW FILTERING.
     * Each range is fetched in one shot (no driver-side paging), so this value should
     * be high enough that each slice has fewer rows than available heap allows.
     * Default: 1000 (safe for up to ~100 lakh rows — ~1000 rows/slice on average).
     */
    private int tokenRangeSplits = 1000;
}
