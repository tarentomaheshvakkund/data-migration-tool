package com.tools.datamigration.adapter.driven.routing;

import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.TargetType;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.DataWritePort;
import lombok.extern.slf4j.Slf4j;

/** Routes writes to Database, Kafka, Cassandra, or Redis based on the template's {@code targetType}. */
@Slf4j
public class RoutingDataWriteAdapter implements DataWritePort {

    private final DataWritePort databaseAdapter;
    private final DataWritePort kafkaAdapter;
    private final DataWritePort cassandraAdapter;
    private final DataWritePort redisAdapter;

    public RoutingDataWriteAdapter(DataWritePort databaseAdapter, DataWritePort kafkaAdapter,
                                   DataWritePort cassandraAdapter, DataWritePort redisAdapter) {
        this.databaseAdapter = databaseAdapter;
        this.kafkaAdapter = kafkaAdapter;
        this.cassandraAdapter = cassandraAdapter;
        this.redisAdapter = redisAdapter;
    }

    @Override
    public MigrationResult write(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {
        DataWritePort resolved = resolveAdapter(template.getTargetType());
        if (log.isDebugEnabled()) {
            log.debug("Routing write to adapter: {}", resolved.targetName());
        }
        return resolved.write(template, source);
    }

    @Override
    public String targetName() {
        return "Routing (%s | %s | %s | %s)".formatted(
                databaseAdapter.targetName(), kafkaAdapter.targetName(),
                cassandraAdapter.targetName(), redisAdapter.targetName());
    }

    /** Selects the target adapter based on the template's declared target type. */
    private DataWritePort resolveAdapter(TargetType targetType) {
        return switch (targetType) {
            case KAFKA     -> kafkaAdapter;
            case CASSANDRA -> cassandraAdapter;
            case REDIS     -> redisAdapter;
            default        -> databaseAdapter;
        };
    }
}
