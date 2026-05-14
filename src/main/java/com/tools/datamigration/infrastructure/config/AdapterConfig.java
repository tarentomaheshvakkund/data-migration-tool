package com.tools.datamigration.infrastructure.config;

import com.tools.datamigration.adapter.driven.cassandra.CassandraDataWriteAdapter;
import com.tools.datamigration.adapter.driven.cassandra.CassandraTableReaderAdapter;
import com.tools.datamigration.adapter.driven.database.JdbcDataWriteAdapter;
import com.tools.datamigration.adapter.driven.database.PostgresDataWriteAdapter;
import com.tools.datamigration.adapter.driven.database.PostgresTableReaderAdapter;
import com.tools.datamigration.adapter.driven.kafka.KafkaDataWriteAdapter;
import com.tools.datamigration.adapter.driven.redis.JedisRedisDataWriteAdapter;
import com.tools.datamigration.adapter.driven.redis.LettuceRedisDataWriteAdapter;
import com.tools.datamigration.adapter.driven.redis.RedisDataWriteAdapter;
import com.tools.datamigration.adapter.driven.routing.RoutingDataWriteAdapter;
import com.tools.datamigration.core.port.driven.DataWritePort;
import com.tools.datamigration.core.port.driven.FailedRowRepository;
import com.tools.datamigration.core.port.driven.TableReaderPort;
import com.tools.datamigration.core.port.driving.ExportTableUseCase;
import com.tools.datamigration.core.usecase.ExportService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Locale;

/**
 * Infrastructure configuration that wires the correct outbound write adapters
 * and composes them behind a routing adapter.
 *
 * <p>The routing adapter selects between Database and Kafka at runtime based on
 * the template's {@code targetType} field.
 */
@Configuration
@Slf4j
public class AdapterConfig {

    private final String datasourceUrl;
    private final CassandraProperties cassandraProperties;

    public AdapterConfig(ServerProperties serverProperties,
                         CassandraProperties cassandraProperties) {
        this.datasourceUrl = serverProperties.getDatasourceUrl();
        this.cassandraProperties = cassandraProperties;
    }

    /**
     * Registers a routing {@link DataWritePort} that delegates to the appropriate
     * target adapter (Database or Kafka) based on the migration template.
     */
    @Bean
    public DataWritePort dataWritePort(DataSource dataSource,
                                       KafkaTemplate<String, String> kafkaTemplate,
                                       ObjectMapper objectMapper,
                                       FailedRowRepository failedRowRepository) {
        DataWritePort dbAdapter = createDatabaseAdapter(dataSource, failedRowRepository);
        DataWritePort kafkaAdapter = new KafkaDataWriteAdapter(kafkaTemplate, objectMapper,
                failedRowRepository);
        DataWritePort cassandraAdapter = new CassandraDataWriteAdapter(
                cassandraProperties.getMaxInflight(),
                cassandraProperties.getRequestTimeoutSeconds(),
                objectMapper,
                failedRowRepository);

        DataWritePort redisAdapter = new RedisDataWriteAdapter(
                new LettuceRedisDataWriteAdapter(objectMapper),
                new JedisRedisDataWriteAdapter(objectMapper));

        if (log.isInfoEnabled()) {
            log.info("Write adapters registered: DB={}, Kafka={}, Cassandra={}, Redis={}",
                    dbAdapter.targetName(), kafkaAdapter.targetName(),
                    cassandraAdapter.targetName(), redisAdapter.targetName());
        }

        return new RoutingDataWriteAdapter(dbAdapter, kafkaAdapter, cassandraAdapter, redisAdapter);
    }

    private DataWritePort createDatabaseAdapter(DataSource dataSource,
                                                FailedRowRepository failedRowRepository) {
        if (isPostgres(datasourceUrl)) {
            log.info("Database adapter: PostgreSQL (COPY protocol)");
            return new PostgresDataWriteAdapter(dataSource, failedRowRepository);
        }
        log.info("Database adapter: Generic JDBC (batch) — url={}", datasourceUrl);
        return new JdbcDataWriteAdapter(dataSource, failedRowRepository);
    }

    private boolean isPostgres(String url) {
        if (url == null || url.isBlank()) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.contains("postgresql") || lower.contains("postgres");
    }

    /**
     * Registers all {@link TableReaderPort} implementations behind a routing
     * adapter for the export use case.
     */
    @Bean
    public ExportTableUseCase exportTableUseCase(DataSource dataSource) {
        List<TableReaderPort> readers = List.of(
                new PostgresTableReaderAdapter(dataSource),
                new CassandraTableReaderAdapter(cassandraProperties));
        return new ExportService(readers);
    }
}
