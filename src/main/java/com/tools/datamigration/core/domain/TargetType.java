package com.tools.datamigration.core.domain;

/**
 * The target system where migration data should be written.
 */
public enum TargetType {

    /** Write to a relational database via JDBC/COPY. */
    DATABASE,

    /** Produce events to a Kafka topic. */
    KAFKA,

    /** Write to an Apache Cassandra cluster via CQL. */
    CASSANDRA,

    /** Write to a Redis server as key-value pairs with optional TTL. */
    REDIS
}
