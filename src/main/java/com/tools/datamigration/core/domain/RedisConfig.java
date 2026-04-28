package com.tools.datamigration.core.domain;

import com.tools.datamigration.core.util.Constants;
import lombok.Getter;
import lombok.Setter;

/**
 * Runtime-configurable Redis connection settings parsed from the migration YAML template.
 *
 * <p>Example YAML (Lettuce — bulk ingestion):
 * <pre>
 * redis:
 *   host: localhost
 *   port: 6379
 *   database: 0
 *   clientType: LETTUCE
 *   keyPattern: "records:{id}"
 *   ttlSeconds: 86400
 * </pre>
 *
 * <p>Example YAML (Jedis — transactional writes):
 * <pre>
 * redis:
 *   host: localhost
 *   port: 6379
 *   clientType: JEDIS
 *   keyPattern: "user:{email}"
 *   ttlSeconds: 3600
 * </pre>
 */
@Getter
@Setter
public class RedisConfig {

    private String host = "localhost";
    private int port = 6379;

    /** Optional — leave blank when Redis has no authentication. */
    private String password;

    /** Redis logical database index (0–15). Default: 0. */
    private int database = 0;

    /**
     * Which Redis client implementation to use.
     * {@link RedisClientType#LETTUCE} (default) for bulk/pipelined ingestion.
     * {@link RedisClientType#JEDIS} for simpler synchronous writes.
     */
    private RedisClientType clientType = RedisClientType.LETTUCE;

    /**
     * Key pattern with {@code {fieldName}} placeholders replaced with row values at runtime.
     * Example: {@code "records:{id}"} → {@code "records:abc-123"}.
     * Multiple placeholders are supported: {@code "org:{orgId}:user:{userId}"}.
     */
    private String keyPattern;

    /**
     * Time-to-live in seconds. {@code 0} means no expiry (keys persist indefinitely).
     * Example: {@code 86400} = 24 hours, {@code 3600} = 1 hour.
     */
    private long ttlSeconds = 0;

    /**
     * Number of commands to accumulate before flushing the Lettuce pipeline.
     * Ignored when {@code clientType = JEDIS}.
     * Default: 1000.
     */
    private int pipelineFlushSize = 1000;

    public void validate() {
        if (keyPattern == null || keyPattern.isBlank()) {
            throw new IllegalArgumentException(Constants.REDIS_KEY_PATTERN_REQUIRED);
        }
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException(Constants.REDIS_HOST_REQUIRED);
        }
        if (port <= 0 || port > 65535) {
            throw new IllegalArgumentException(Constants.REDIS_PORT_INVALID.formatted(port));
        }
    }
}
