package com.tools.datamigration.core.domain;

import com.tools.datamigration.core.util.Constants;
import com.tools.datamigration.core.util.SqlIdentifierUtil;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Root domain object parsed from a migration YAML template file.
 *
 * <p>Sample YAML:
 * <pre>
 * tableName: cb_users
 * operation: UPSERT
 * batchSize: 10000
 * columns:
 *   - name: wid
 *     csvHeader: user_id
 *     type: UUID
 *     primaryKey: true
 *   - name: email
 *     csvHeader: email_address
 *     type: STRING
 *   - name: created_at
 *     csvHeader: created_date
 *     type: TIMESTAMP
 *     nullable: true
 * </pre>
 */
@Getter
@Setter
public class MigrationTemplate {

    /** Where to read data from: CSV (default) or KAFKA. */
    private SourceType sourceType = SourceType.CSV;

    /** Where to write: DATABASE (default) or KAFKA. */
    private TargetType targetType = TargetType.DATABASE;

    /** Target database table name (required when targetType = DATABASE). */
    private String tableName;

    /** DML operation: INSERT, UPSERT, or UPDATE. Defaults to INSERT. */
    private Operation operation = Operation.INSERT;

    /**
     * Number of rows processed per JDBC batch, COPY flush, or Kafka send batch.
     * Tune based on row width and available heap. Default: 10,000.
     */
    private int batchSize = 10_000;

    /** Kafka-specific configuration (required when targetType = KAFKA). */
    private KafkaConfig kafka;

    /** Kafka consumer configuration (required when sourceType = KAFKA). */
    private KafkaSourceConfig kafkaSource;

    /** Cassandra connection configuration (required when targetType = CASSANDRA). */
    private CassandraConfig cassandra;

    /** Redis connection and key-mapping configuration (required when targetType = REDIS). */
    private RedisConfig redis;

    /** Column definitions mapping CSV headers to DB columns or Kafka event fields. */
    private List<ColumnDefinition> columns = new ArrayList<>();

    /**
     * Optional job identifier set programmatically by {@code AsyncMigrationService}
     * before executing an async job. {@code null} on synchronous {@code /execute} calls.
     * Not parsed from the YAML template.
     */
    private String jobId;

    /** Returns only the columns that are part of the primary key. */
    public List<ColumnDefinition> getPrimaryKeyColumns() {
        return columns.stream().filter(ColumnDefinition::isPrimaryKey).toList();
    }

    /** Returns columns that are NOT part of the primary key (used in SET clauses). */
    public List<ColumnDefinition> getNonPrimaryKeyColumns() {
        return columns.stream().filter(c -> !c.isPrimaryKey()).toList();
    }

    /**
     * Validates that the template is internally consistent before migration starts.
     *
     * @throws IllegalArgumentException if any required field is missing or invalid
     */
    public void validate() {
        validateColumns();
        validateBatchSize();

        if (sourceType == SourceType.KAFKA) {
            validateKafkaSource();
        }

        switch (targetType) {
            case KAFKA      -> validateKafkaTarget();
            case CASSANDRA  -> validateCassandraTarget();
            case REDIS      -> validateRedisTarget();
            default         -> validateDatabaseTarget();
        }
    }

    /** Ensures at least one column is defined. */
    private void validateColumns() {
        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException(Constants.COLUMNS_REQUIRED);
        }
    }

    /** Ensures batchSize is within a safe, positive range. */
    private void validateBatchSize() {
        if (batchSize <= 0 || batchSize > Constants.MAX_BATCH_SIZE) {
            throw new IllegalArgumentException(
                    Constants.BATCH_SIZE_INVALID.formatted(Constants.MAX_BATCH_SIZE, batchSize));
        }
    }

    /** Validates Kafka source requirements. */
    private void validateKafkaSource() {
        if (kafkaSource == null) {
            throw new IllegalArgumentException(Constants.KAFKA_SOURCE_CONFIG_REQUIRED);
        }
        kafkaSource.validate();
    }

    /** Validates Kafka-specific requirements. */
    private void validateKafkaTarget() {
        if (kafka == null) {
            throw new IllegalArgumentException(Constants.KAFKA_TARGET_CONFIG_REQUIRED);
        }
        kafka.validate();
    }

    /** Validates Cassandra-specific requirements: config, table name, PKs, and CQL identifiers. */
    private void validateCassandraTarget() {
        if (cassandra == null) {
            throw new IllegalArgumentException(Constants.CASSANDRA_CONFIG_REQUIRED);
        }
        cassandra.validate();
        if (tableName == null || tableName.isBlank()) {
            throw new IllegalArgumentException(Constants.CASSANDRA_TABLE_REQUIRED);
        }
        if (!Constants.SAFE_CQL_IDENTIFIER_PATTERN.matcher(tableName).matches()) {
            throw new IllegalArgumentException(
                    Constants.CASSANDRA_TABLE_INVALID.formatted(tableName));
        }
        if (getPrimaryKeyColumns().isEmpty()) {
            throw new IllegalArgumentException(Constants.CASSANDRA_PK_REQUIRED);
        }
        for (ColumnDefinition col : columns) {
            if (!Constants.SAFE_CQL_IDENTIFIER_PATTERN.matcher(col.getTargetField()).matches()) {
                throw new IllegalArgumentException(
                        Constants.CASSANDRA_TABLE_INVALID.formatted(col.getTargetField()));
            }
        }
    }

    /** Validates Redis-specific requirements: config and keyPattern. */
    private void validateRedisTarget() {
        if (redis == null) {
            throw new IllegalArgumentException(Constants.REDIS_CONFIG_REQUIRED);
        }
        redis.validate();
    }

    /** Validates database-specific requirements: table name, PKs, and SQL identifiers. */
    private void validateDatabaseTarget() {
        if (tableName == null || tableName.isBlank()) {
            throw new IllegalArgumentException(Constants.TABLE_NAME_REQUIRED);
        }
        if (operationRequiresPrimaryKey() && getPrimaryKeyColumns().isEmpty()) {
            throw new IllegalArgumentException(
                    Constants.PRIMARY_KEY_REQUIRED.formatted(operation));
        }
        validateIdentifiers();
    }

    /** Returns true if the current operation requires at least one primary key column. */
    private boolean operationRequiresPrimaryKey() {
        return operation == Operation.UPSERT || operation == Operation.UPDATE;
    }

    /**
     * Validates all SQL identifiers against the safe allowlist to prevent SQL injection
     * via the template file (OWASP A03).
     */
    private void validateIdentifiers() {
        SqlIdentifierUtil.validate(tableName, "tableName");
        for (ColumnDefinition col : columns) {
            SqlIdentifierUtil.validate(col.getTargetField(), "column '%s'".formatted(col.getTargetField()));
        }
    }

    public List<ColumnDefinition> getColumns() { return Collections.unmodifiableList(columns); }

    public void setColumns(List<ColumnDefinition> columns) {
        this.columns = columns != null ? new ArrayList<>(columns) : new ArrayList<>();
    }
}
