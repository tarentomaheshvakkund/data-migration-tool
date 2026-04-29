package com.tools.datamigration.infrastructure.config;

import com.tools.datamigration.core.util.Constants;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Centralized holder for all externalized application properties.
 *
 * <p>All {@code @Value} injections are confined to this single class.
 * Every other class receives its configuration by depending on this bean,
 * keeping property keys in {@link Constants} and out of scattered constructor parameters.
 */
@Getter
@Setter
@Component
public class ServerProperties {

    @Value(Constants.PROP_DATASOURCE_URL)
    private String datasourceUrl;

    @Value(Constants.PROP_KAFKA_BOOTSTRAP_SERVERS)
    private String kafkaBootstrapServers;

    @Value(Constants.PROP_CASSANDRA_MAX_INFLIGHT)
    private int cassandraMaxInflight;

    @Value(Constants.PROP_CASSANDRA_REQ_TIMEOUT)
    private int cassandraRequestTimeoutSeconds;

    @Value(Constants.PROP_EXPORT_OUTPUT_DIR)
    private String exportOutputDir;

    @Value(Constants.PROP_ASYNC_CORE_POOL_SIZE)
    private int asyncCorePoolSize;

    @Value(Constants.PROP_ASYNC_MAX_POOL_SIZE)
    private int asyncMaxPoolSize;

    @Value(Constants.PROP_ASYNC_QUEUE_CAPACITY)
    private int asyncQueueCapacity;

    @Value(Constants.PROP_MIGRATION_ASYNC_CORE_POOL_SIZE)
    private int migrationAsyncCorePoolSize;

    @Value(Constants.PROP_MIGRATION_ASYNC_MAX_POOL_SIZE)
    private int migrationAsyncMaxPoolSize;

    @Value(Constants.PROP_MIGRATION_ASYNC_QUEUE_CAPACITY)
    private int migrationAsyncQueueCapacity;
}
