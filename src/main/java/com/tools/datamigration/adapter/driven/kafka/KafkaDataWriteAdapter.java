package com.tools.datamigration.adapter.driven.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
import com.tools.datamigration.core.domain.FailedRow;
import com.tools.datamigration.core.domain.KafkaConfig;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.DataWritePort;
import com.tools.datamigration.core.port.driven.FailedRowRepository;
import com.tools.datamigration.core.util.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Outbound adapter that produces CSV rows as Kafka events at high throughput.
 *
 * <p>Design for speed (few lakh events per minute):
 * <ul>
 *   <li>Asynchronous sends — fires records without blocking on each ack</li>
 *   <li>Batched flushes — flushes after each CSV chunk (aligned with {@code batchSize})</li>
 *   <li>Producer-level batching via {@code batch.size} and {@code linger.ms}</li>
 *   <li>LZ4 compression to reduce network I/O</li>
 * </ul>
 */
@Slf4j
public class KafkaDataWriteAdapter implements DataWritePort {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper mapper;
    private final FailedRowRepository failedRowRepository;

    /**
     * @param kafkaTemplate       Spring-managed Kafka template for producing string messages
     * @param mapper              Spring-configured ObjectMapper for JSON serialization
     * @param failedRowRepository repository for buffering per-row send failures
     */
    public KafkaDataWriteAdapter(KafkaTemplate<String, String> kafkaTemplate,
                                 ObjectMapper mapper,
                                 FailedRowRepository failedRowRepository) {
        this.kafkaTemplate       = kafkaTemplate;
        this.mapper              = mapper;
        this.failedRowRepository = failedRowRepository;
    }

    /**
     * Reads all chunks from the data source and produces each row as a Kafka message.
     * Sends are asynchronous; flushes happen per chunk to bound memory usage.
     *
     * @param template validated migration template with Kafka configuration
     * @param source   data source providing rows in chunks
     * @return {@link MigrationResult} with send/fail counts and elapsed time
     * @throws MigrationException on serialization or Kafka producer failure
     */
    @Override
    public MigrationResult write(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {

        KafkaConfig kafkaConfig = template.getKafka();
        String topic = kafkaConfig.getTopic();

        log.info("Kafka produce starting — topic={}, batchSize={}", topic, template.getBatchSize());

        long startMs = System.currentTimeMillis();
        ProduceContext ctx = new ProduceContext(topic, template.getJobId());

        try {
            processAllChunks(template, source, kafkaConfig, ctx);
            awaitAllPendingSends(ctx.pendingFutures);
        } catch (IOException ex) {
            throw new MigrationException("Kafka write failed for topic: " + topic, ex);
        }
        long elapsedMs = System.currentTimeMillis() - startMs;
        log.info("Kafka produce finished — topic={}, totalRows={}, sent={}, failed={}, elapsed={}ms",
                topic, source.getTotalRowsRead(), ctx.sent.get(), ctx.failed.get(), elapsedMs);

        return MigrationResult.of(topic, Constants.KAFKA_PRODUCE_OPERATION,
                source.getTotalRowsRead(), ctx.sent.get(), 0, ctx.failed.get(), elapsedMs);
    }

    @Override
    public String targetName() {
        return Constants.KAFKA_ADAPTER_NAME;
    }

    /**
     * Iterates through all CSV chunks, producing each row as a Kafka record
     * and flushing after each chunk.
     */
    private void processAllChunks(MigrationTemplate template, DataSourcePort source,
                                  KafkaConfig kafkaConfig, ProduceContext ctx)
            throws IOException {

        List<Map<String, String>> chunk = source.nextChunk();
        while (!chunk.isEmpty()) {
            produceChunk(chunk, template.getColumns(), kafkaConfig, ctx);
            kafkaTemplate.flush();
            logProgressIfNeeded(ctx.topic, source.getTotalRowsRead(), ctx.sent.get(), ctx.failed.get());
            chunk = source.nextChunk();
        }
    }

    /**
     * Produces all rows in a single chunk as asynchronous Kafka sends.
     * Serialisation errors are caught per-row and recorded in {@link FailedRowRepository}
     * without aborting the remaining rows in the chunk.
     */
    private void produceChunk(List<Map<String, String>> chunk,
                              List<ColumnDefinition> columns,
                              KafkaConfig kafkaConfig, ProduceContext ctx) {

        for (Map<String, String> row : chunk) {
            long rowIndex = ctx.rowIndex.incrementAndGet();
            String value;
            try {
                value = buildEventJson(row, columns, kafkaConfig);
            } catch (MigrationException ex) {
                ctx.failed.incrementAndGet();
                recordFailedRow(ctx.jobId, rowIndex, row, ex.getMessage());
                continue;
            }
            String key = resolveMessageKey(row, kafkaConfig.getKeyField());

            CompletableFuture<SendResult<String, String>> future =
                    kafkaTemplate.send(new ProducerRecord<>(ctx.topic, key, value));

            final Map<String, String> capturedRow = row;
            future.whenComplete((result, ex) -> {
                if (ex != null) {
                    ctx.failed.incrementAndGet();
                    recordFailedRow(ctx.jobId, rowIndex, capturedRow, ex.getMessage());
                    log.warn("Failed to send record to topic={}", ctx.topic, ex);
                } else {
                    ctx.sent.incrementAndGet();
                }
            });

            ctx.pendingFutures.add(future);
        }
    }

    /**
     * Extracts the message key from the row using the configured key field.
     *
     * @return the key value, or {@code null} for round-robin partitioning
     */
    private String resolveMessageKey(Map<String, String> row, String keyField) {
        return (keyField != null) ? row.get(keyField) : null;
    }

    /**
     * Blocks until all in-flight Kafka sends have completed.
     * Individual send failures are already handled in the {@code whenComplete} callback
     * (logged and counted); the allOf stage must not re-throw them.
     */
    private void awaitAllPendingSends(
            List<CompletableFuture<SendResult<String, String>>> pendingFutures) {
        CompletableFuture.allOf(pendingFutures.toArray(CompletableFuture[]::new))
                .exceptionally(ex -> null)
                .join();
    }

    /**
     * Logs progress at fixed row-count intervals to avoid excessive log output.
     */
    private void logProgressIfNeeded(String topic, long totalRead, long sentCount, long failedCount) {
        if (totalRead % Constants.PROGRESS_LOG_INTERVAL == 0) {
            log.info("Kafka progress — topic={}, rowsRead={}, sent={}, failed={}",
                    topic, totalRead, sentCount, failedCount);
        }
    }

    /**
     * Serializes a CSV row to JSON, optionally wrapped in an event envelope
     * based on the Kafka configuration.
     */
    private String buildEventJson(Map<String, String> row,
                                  List<ColumnDefinition> columns,
                                  KafkaConfig kafkaConfig) throws MigrationException {
        try {
            Map<String, Object> data = buildTypedDataPayload(row, columns);

            if (kafkaConfig.hasEnvelope()) {
                return mapper.writeValueAsString(buildEnvelope(kafkaConfig, data));
            }
            return mapper.writeValueAsString(data);
        } catch (JsonProcessingException ex) {
            throw new MigrationException("Failed to serialize row to JSON", ex);
        }
    }

    /**
     * Converts raw CSV string values to typed Java objects for clean JSON serialization.
     */
    private Map<String, Object> buildTypedDataPayload(Map<String, String> row,
                                                      List<ColumnDefinition> columns) {
        Map<String, Object> data = LinkedHashMap.newLinkedHashMap(columns.size());
        for (ColumnDefinition col : columns) {
            String rawValue = row.get(col.getSourceField());
            data.put(col.getTargetField(), castValue(rawValue, col.getType()));
        }
        return data;
    }

    /**
     * Wraps the data payload in an event envelope containing metadata fields.
     */
    private Map<String, Object> buildEnvelope(KafkaConfig kafkaConfig, Map<String, Object> data) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put(Constants.EVENT_TYPE_FIELD, kafkaConfig.getEventType());
        envelope.put(Constants.TIMESTAMP_FIELD, Instant.now().toString());
        envelope.putAll(kafkaConfig.getWrapperFields());
        envelope.put(Constants.DATA_FIELD, data);
        return envelope;
    }

    /**
     * Casts a raw CSV string to the appropriate Java type for JSON serialization.
     * JSON-type values are kept as raw strings to avoid injection via untrusted
     * JSON structures embedded in CSV cells.
     */
    private Object castValue(String raw, ColumnType type) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (type) {
            case STRING, UUID, TIMESTAMP, DATE, JSON, LIST, SET -> raw;
            case INTEGER  -> Integer.parseInt(raw.trim());
            case LONG     -> Long.parseLong(raw.trim());
            case DOUBLE   -> Double.parseDouble(raw.trim());
            case BOOLEAN  -> "true".equalsIgnoreCase(raw.trim())
                    || "1".equals(raw.trim())
                    || "yes".equalsIgnoreCase(raw.trim());
        };
    }

    private void recordFailedRow(String jobId, long rowIndex,
                                 Map<String, String> sourceData, String error) {
        if (jobId != null) {
            failedRowRepository.add(jobId, new FailedRow(rowIndex, Map.copyOf(sourceData), error));
        }
    }

    /**
     * Groups mutable state for a single produce job to reduce parameter counts.
     */
    private static final class ProduceContext {
        final String topic;
        final String jobId;
        final AtomicLong rowIndex = new AtomicLong(0);
        final AtomicLong sent   = new AtomicLong();
        final AtomicLong failed = new AtomicLong();
        final List<CompletableFuture<SendResult<String, String>>> pendingFutures = new ArrayList<>();

        ProduceContext(String topic, String jobId) {
            this.topic  = topic;
            this.jobId  = jobId;
        }
    }
}
