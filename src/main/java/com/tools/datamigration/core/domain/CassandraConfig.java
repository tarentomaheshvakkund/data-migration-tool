package com.tools.datamigration.core.domain;

import com.tools.datamigration.core.util.Constants;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * Runtime-configurable Cassandra connection settings parsed from the YAML template.
 *
 * <p>Example YAML:
 * <pre>
 * cassandra:
 *   contactPoints:
 *     - "localhost:9042"
 *   localDatacenter: datacenter1
 *   keyspace: sunbird
 *   username: cassandra
 *   password: cassandra
 * </pre>
 */
@Getter
@Setter
public class CassandraConfig {

    private List<String> contactPoints = new ArrayList<>();
    private String localDatacenter = "datacenter1";
    private String keyspace;
    private String username;
    private String password;

    /**
     * Validates that required Cassandra fields are present and safe.
     *
     * @throws IllegalArgumentException if contact points or keyspace are missing/invalid
     */
    public void validate() {
        if (contactPoints == null || contactPoints.isEmpty()) {
            throw new IllegalArgumentException(Constants.CASSANDRA_CONTACT_POINTS_REQUIRED);
        }
        if (keyspace == null || keyspace.isBlank()) {
            throw new IllegalArgumentException(Constants.CASSANDRA_KEYSPACE_REQUIRED);
        }
        if (!Constants.SAFE_CQL_IDENTIFIER_PATTERN.matcher(keyspace).matches()) {
            throw new IllegalArgumentException(
                    Constants.CASSANDRA_KEYSPACE_INVALID.formatted(keyspace));
        }
    }
}
