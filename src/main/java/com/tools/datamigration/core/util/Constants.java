package com.tools.datamigration.core.util;

import java.util.regex.Pattern;

/**
 * Centralized string constants used across the application.
 * Prevents duplication and provides a single place to maintain messages and patterns.
 */
public final class Constants {

    private Constants() {}

    // ---- Property keys (used in @Value annotations via ServerProperties) ----
    public static final String PROP_DATASOURCE_URL           = "${spring.datasource.url:}";
    public static final String PROP_KAFKA_BOOTSTRAP_SERVERS  = "${spring.kafka.bootstrap-servers:localhost:9092}";
    public static final String PROP_CASSANDRA_MAX_INFLIGHT   = "${cassandra.max-inflight:500}";
    public static final String PROP_CASSANDRA_REQ_TIMEOUT    = "${cassandra.request-timeout-seconds:30}";
    public static final String PROP_EXPORT_OUTPUT_DIR        = "${export.output-dir:/tmp/datamigration-exports}";
    public static final String PROP_ASYNC_CORE_POOL_SIZE     = "${export.async.core-pool-size:2}";
    public static final String PROP_ASYNC_MAX_POOL_SIZE      = "${export.async.max-pool-size:10}";
    public static final String PROP_ASYNC_QUEUE_CAPACITY     = "${export.async.queue-capacity:25}";

    /** Safe Kafka topic name — letters, digits, dots, hyphens, underscores. */
    public static final Pattern SAFE_TOPIC_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]+$");

    /** Safe SQL identifier — starts with letter or underscore, then alphanumerics/underscores. */
    public static final Pattern SAFE_SQL_IDENTIFIER_PATTERN = Pattern.compile("^[a-zA-Z_]\\w*$");
    public static final Pattern SAFE_CQL_IDENTIFIER_PATTERN = Pattern.compile("^[a-zA-Z_]\\w*$");

    public static final long MAX_POLL_TIMEOUT_MS = 60_000L;
    public static final int MAX_BATCH_SIZE = 500_000;
    public static final int MAX_WRAPPER_FIELDS = 20;
    public static final long MAX_TEMPLATE_SIZE = 1_048_576L;
    public static final long PROGRESS_LOG_INTERVAL = 100_000L;

    /** MDC key used by Logback's SiftingAppender to route logs into per-job files. */
    public static final String MDC_JOB_ID = "jobId";

    public static final String DEFAULT_CONSUMER_GROUP_ID = "data-migration-consumer";
    public static final String KAFKA_PRODUCE_OPERATION = "KAFKA_PRODUCE";

    public static final String EVENT_TYPE_FIELD = "eventType";
    public static final String DATA_FIELD = "data";
    public static final String TIMESTAMP_FIELD = "timestamp";

    public static final String POSTGRES_ADAPTER_NAME = "PostgreSQL (COPY)";
    public static final String JDBC_ADAPTER_NAME = "Generic JDBC (batch)";
    public static final String KAFKA_ADAPTER_NAME = "Kafka";
    public static final String CASSANDRA_ADAPTER_NAME = "Cassandra (CQL batch)";

    public static final String MIGRATION_SUCCESS_MSG = "Migration completed successfully";
    public static final String MIGRATION_FAILED_MSG = "Migration failed. Check server logs for details.";
    public static final String FILE_READ_ERROR_MSG = "Failed to read uploaded file";
    public static final String UNEXPECTED_ERROR_MSG = "An unexpected error occurred";
    public static final String YAML_PARSE_ERROR_PREFIX = "Could not parse migration template YAML: ";

    public static final String KAFKA_SRC_TOPIC_REQUIRED =
            "kafkaSource.topic is required when sourceType is KAFKA";
    public static final String KAFKA_SRC_TOPIC_INVALID =
            "kafkaSource.topic contains invalid characters: '%s'. Only letters, digits, dots, hyphens, and underscores are allowed.";
    public static final String KAFKA_SRC_POLL_TIMEOUT_INVALID =
            "kafkaSource.pollTimeoutMs must be between 1 and %d, got %d";
    public static final String KAFKA_SRC_TIMESTAMP_ORDER_INVALID =
            "kafkaSource.fromTimestamp (%s) must not be after toTimestamp (%s)";
    public static final String TIMESTAMP_FORMAT_INVALID =
            "%s must be a valid ISO-8601 date (yyyy-MM-dd) or datetime (yyyy-MM-ddTHH:mm:ss), got '%s'";

    public static final String KAFKA_TGT_TOPIC_REQUIRED =
            "kafka.topic is required when targetType is KAFKA";
    public static final String KAFKA_TGT_TOPIC_INVALID =
            "kafka.topic contains invalid characters: '%s'. Only letters, digits, dots, hyphens, and underscores are allowed.";
    public static final String KAFKA_WRAPPER_FIELDS_EXCEEDED =
            "kafka.wrapperFields exceeds the maximum of %d entries";

    public static final String COLUMNS_REQUIRED =
            "Migration template: at least one column definition is required";
    public static final String BATCH_SIZE_INVALID =
            "Migration template: batchSize must be between 1 and %d, got %d";
    public static final String KAFKA_SOURCE_CONFIG_REQUIRED =
            "Migration template: 'kafkaSource' configuration is required when sourceType is KAFKA";
    public static final String KAFKA_TARGET_CONFIG_REQUIRED =
            "Migration template: 'kafka' configuration is required when targetType is KAFKA";
    public static final String TABLE_NAME_REQUIRED =
            "Migration template: 'tableName' is required";
    public static final String PRIMARY_KEY_REQUIRED =
            "Migration template: at least one column must have 'primaryKey: true' for %s operations";

    public static final String FILE_MISSING_OR_EMPTY =
            "Required file '%s' is missing or empty";
    public static final String TEMPLATE_SIZE_EXCEEDED =
            "Template file exceeds the maximum allowed size of %d bytes";

    public static final String SQL_ID_BLANK =
            "SQL identifier for '%s' must not be null or blank";
    public static final String SQL_ID_INVALID =
            "SQL identifier for '%s' contains invalid characters: '%s'. "
                    + "Only letters, digits, and underscores are allowed, "
                    + "and must start with a letter or underscore.";

    public static final String TIMESTAMP_PARSE_ERROR =
            "Cannot parse TIMESTAMP value '%s': not ISO-8601 and not epoch-millis";

    public static final String CASSANDRA_CONFIG_REQUIRED =
            "Migration template: 'cassandra' configuration is required when targetType is CASSANDRA";
    public static final String CASSANDRA_CONTACT_POINTS_REQUIRED =
            "cassandra.contactPoints must not be empty";
    public static final String CASSANDRA_KEYSPACE_REQUIRED =
            "cassandra.keyspace is required";
    public static final String CASSANDRA_KEYSPACE_INVALID =
            "cassandra.keyspace contains invalid characters: '%s'. Only letters, digits, and underscores are allowed.";
    public static final String CASSANDRA_TABLE_REQUIRED =
            "Migration template: 'tableName' is required when targetType is CASSANDRA";
    public static final String CASSANDRA_TABLE_INVALID =
            "tableName contains invalid CQL characters: '%s'. Only letters, digits, and underscores are allowed.";
    public static final String CASSANDRA_PK_REQUIRED =
            "Cassandra requires at least one column with 'primaryKey: true'";

    public static final String CASSANDRA_WRITE_STARTING =
            "Cassandra write starting — table={}, operation={}, batchSize={}";
    public static final String CASSANDRA_CQL_PREPARED = "Prepared CQL: {}";
    public static final String CASSANDRA_PROGRESS = "Cassandra progress — table={}, rows={}";
    public static final String CASSANDRA_MIGRATION_COMPLETE =
            "Cassandra migration complete — table={}, op={}, rows={}, affected={}, ms={}";
    public static final String CASSANDRA_MIGRATION_FAILED =
            "Cassandra migration failed for table '%s': %s";

    public static final String CQL_INSERT = "INSERT INTO %s.%s (%s) VALUES (%s)";
    public static final String CQL_UPDATE = "UPDATE %s.%s SET %s WHERE %s";

    // ---- Redis ----
    public static final String REDIS_ADAPTER_NAME_LETTUCE = "Redis (Lettuce pipeline)";
    public static final String REDIS_ADAPTER_NAME_JEDIS   = "Redis (Jedis sync)";
    public static final String REDIS_KEY_PATTERN_REQUIRED =
            "redis.keyPattern is required when targetType is REDIS";
    public static final String REDIS_HOST_REQUIRED =
            "redis.host must not be blank";
    public static final String REDIS_PORT_INVALID =
            "redis.port must be between 1 and 65535, got %d";
    public static final String REDIS_CONFIG_REQUIRED =
            "Migration template: 'redis' configuration is required when targetType is REDIS";
    public static final String REDIS_WRITE_STARTING =
            "Redis write starting — keyPattern={}, clientType={}, batchSize={}";
    public static final String REDIS_PROGRESS =
            "Redis progress — keysWritten={}";
    public static final String REDIS_MIGRATION_COMPLETE =
            "Redis migration complete — keyPattern={}, keysWritten={}, ms={}";
    public static final String REDIS_MIGRATION_FAILED =
            "Redis migration failed — keyPattern='%s': %s";

    // ---- Export ----
    public static final String EXPORT_NO_ADAPTER =
            "No export adapter registered for source type: %s";
    public static final String EXPORT_FAILED =
            "Export failed for table '%s': %s";
    public static final String EXPORT_SOURCE_TYPE_REQUIRED =
            "Export template: 'sourceType' is required";
    public static final String EXPORT_CASSANDRA_CONFIG_REQUIRED =
            "Export template: 'cassandra' configuration is required when sourceType is CASSANDRA";

    public static final String PROP_MIGRATION_ASYNC_CORE_POOL_SIZE = "${migration.async.core-pool-size:4}";
    public static final String PROP_MIGRATION_ASYNC_MAX_POOL_SIZE  = "${migration.async.max-pool-size:10}";
    public static final String PROP_MIGRATION_ASYNC_QUEUE_CAPACITY = "${migration.async.queue-capacity:50}";

    // ---- Async Job Tracking (Phase 1) ----
    public static final String JOB_NOT_FOUND_MSG       = "No migration job found with jobId=%s";
    public static final String JOB_SUBMIT_ACCEPTED_MSG = "Migration job submitted";
    public static final String JOB_LIST_RETRIEVED_MSG  = "Job list retrieved";
    public static final String JOB_STATUS_RETRIEVED_MSG = "Job status retrieved";

    // ---- Failed Row Reporting (Phase 3) ----
    public static final String PROP_FAILED_ROW_BUFFER             = "${migration.failed-row-buffer:10000}";
    public static final String MEDIA_TYPE_TEXT_CSV                = "text/csv";
    public static final String MEDIA_TYPE_CSV_UTF8                = "text/csv; charset=UTF-8";
    public static final String FAILED_ROWS_FILENAME_TEMPLATE      = "failed-rows-%s.csv";
    public static final String CONTENT_DISPOSITION_ATTACHMENT_FMT = "attachment; filename=\"%s\"";
}
