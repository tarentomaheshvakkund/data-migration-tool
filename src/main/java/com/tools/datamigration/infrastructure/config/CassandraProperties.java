package com.tools.datamigration.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Typed binding for all {@code cassandra.*} properties in {@code application.properties}.
 * Eliminates "unknown property" IDE warnings and enables auto-completion.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "cassandra")
public class CassandraProperties {

    /** Comma-separated host:port contact points, e.g. localhost:9042 */
    private List<String> contactPoints = List.of("localhost:9042");

    /** Cassandra local datacenter name */
    private String localDatacenter = "datacenter1";

    /** Default keyspace for migrations */
    private String keyspace = "my_keyspace";

    /** Default table name for migrations */
    private String table = "records";

    /** Cassandra username */
    private String username = "cassandra";

    /** Cassandra password — must be set via config or CASSANDRA_PASSWORD env var */
    private String password;

    /** Max number of async in-flight write requests per chunk */
    private int maxInflight = 500;

    /** Per-request timeout in seconds (default 30s for bulk writes) */
    private int requestTimeoutSeconds = 30;
}

