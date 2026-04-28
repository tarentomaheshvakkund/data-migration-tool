package com.tools.datamigration.core.usecase;

import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.SourceType;
import com.tools.datamigration.core.domain.TargetType;
import com.tools.datamigration.core.port.driving.ExecuteMigrationUseCase;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.DataWritePort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Application service that implements the core migration use case.
 *
 * <p>This class is the orchestrator at the heart of the hexagonal architecture.
 * It has zero knowledge of HTTP, CSV files, JDBC, Kafka, or any other infrastructure
 * concern — it only depends on the outbound {@link DataWritePort} port interface.
 *
 * <p>Responsibilities:
 * <ol>
 *   <li>Validates the migration template (domain invariant enforcement)</li>
 *   <li>Delegates writing to the injected {@link DataWritePort}</li>
 *   <li>Logs lifecycle events at INFO level</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MigrationService implements ExecuteMigrationUseCase {

    private final DataWritePort dataWritePort;

    /**
     * Validates the template then delegates execution to the write port.
     *
     * @param template   migration template (table/topic, operation, column mapping)
     * @param dataSource source providing rows in chunks
     * @return {@link MigrationResult} with row counts and timing
     * @throws MigrationException on database, Kafka, or I/O failure
     */
    @Override
    public MigrationResult execute(MigrationTemplate template, DataSourcePort dataSource)
            throws MigrationException {
        template.validate();
        logMigrationStart(template);

        MigrationResult result = dataWritePort.write(template, dataSource);

        if (log.isInfoEnabled()) {
            log.info("Migration finished — target={}, totalRows={}, inserted={}, updated={}, failed={}, elapsed={}",
                    resolveTargetName(template), result.totalRowsRead(),
                    result.rowsInserted(), result.rowsUpdated(),
                    result.rowsFailed(), result.elapsedTime());
        }

        return result;
    }

    /** Logs the start of a migration with context appropriate to the source and target type. */
    private void logMigrationStart(MigrationTemplate template) {
        if (log.isInfoEnabled()) {
            String source = (template.getSourceType() == SourceType.KAFKA)
                    ? "Kafka[%s]".formatted(template.getKafkaSource().getTopic())
                    : "CSV";

            if (template.getTargetType() == TargetType.KAFKA) {
                log.info("Migration starting — source={}, target=Kafka, topic={}, adapter={}",
                        source, template.getKafka().getTopic(), dataWritePort.targetName());
            } else {
                log.info("Migration starting — source={}, target=Database, table={}, operation={}, adapter={}",
                        source, template.getTableName(), template.getOperation(), dataWritePort.targetName());
            }
        }
    }

    /** Resolves a human-readable target name for log messages. */
    private String resolveTargetName(MigrationTemplate template) {
        return (template.getTargetType() == TargetType.KAFKA)
                ? template.getKafka().getTopic()
                : template.getTableName();
    }
}
