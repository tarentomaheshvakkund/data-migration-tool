package com.tools.datamigration.core.domain;

/**
 * Redis client implementation to use for a migration job.
 */
public enum RedisClientType {

    /**
     * Lettuce — non-blocking, Netty-based.
     * Uses async pipelining for maximum throughput on bulk CSV ingestion.
     * A single connection is shared across the entire batch.
     */
    LETTUCE,

    /**
     * Jedis — synchronous, connection-per-call.
     * Simpler mental model; better suited for small/transactional writes
     * where pipelining complexity is not worth it.
     */
    JEDIS
}
