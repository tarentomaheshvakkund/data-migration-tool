package com.tools.datamigration.adapter.driven.datasource;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.core.domain.KafkaSourceConfig;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.util.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndTimestamp;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Outbound adapter that implements {@link DataSourcePort} by consuming messages
 * from a Kafka topic and delivering them as row batches to the migration pipeline.
 *
 * <p>Each Kafka message value is expected to be a JSON object (flat or envelope-wrapped).
 * If the message contains an {@code "eventType"} and {@code "data"} field (envelope format
 * produced by {@code KafkaDataWriteAdapter}), the adapter unwraps it and extracts the
 * inner {@code data} map. Otherwise, the entire JSON object is treated as a flat row.
 *
 * <p>The consumer is created with its own properties, independent of the Spring-managed
 * producer template, to support different group IDs and offset reset strategies per job.
 *
 * <p>Stops consuming when:
 * <ul>
 *   <li>No more messages are returned within the configured poll timeout, OR</li>
 *   <li>The configured {@code maxMessages} limit is reached</li>
 * </ul>
 */
@Slf4j
public class KafkaDataSourceAdapter implements DataSourcePort {

    private static final TypeReference<Map<String, Object>> MAP_TYPE_REF = new TypeReference<>() {};

    private final KafkaConsumer<String, String> consumer;
    private final KafkaSourceConfig config;
    private final int batchSize;
    private final ObjectMapper objectMapper;

    /** Upper bound timestamp in epoch millis. -1 means no upper bound. */
    private final long toTimestampMs;

    private long totalRowsRead = 0;
    private boolean exhausted = false;

    /**
     * Creates a Kafka-backed source adapter.
     *
     * @param bootstrapServers Kafka bootstrap servers (from application properties)
     * @param template         migration template providing batch size and Kafka source config
     * @param objectMapper     Spring-configured ObjectMapper for JSON parsing
     */
    public KafkaDataSourceAdapter(String bootstrapServers, MigrationTemplate template, ObjectMapper objectMapper) {
        this.config = template.getKafkaSource();
        this.batchSize = template.getBatchSize();
        this.toTimestampMs = config.hasToTimestamp() ? config.getToTimestampEpochMs() : -1;
        this.objectMapper = objectMapper;
        this.consumer = createConsumer(bootstrapServers);

        List<String> topicList = Collections.singletonList(config.getTopic());
        if (config.hasFromTimestamp()) {
            long fromMs = config.getFromTimestampEpochMs();
            consumer.subscribe(topicList, rebalanceListener(partitions -> seekToTimestamp(partitions, fromMs)));
        } else if (config.isFromBeginning()) {
            consumer.subscribe(topicList, rebalanceListener(partitions -> {
                log.info("Seeking to beginning for {} partition(s)", partitions.size());
                consumer.seekToBeginning(partitions);
            }));
        } else {
            consumer.subscribe(topicList);
        }
        String fromTsLabel = config.hasFromTimestamp() ? config.getFromTimestamp() : "none";
        String toTsLabel   = config.hasToTimestamp()   ? config.getToTimestamp()   : "none";
        Object maxMsgLabel = config.hasMessageLimit()  ? config.getMaxMessages()   : "unlimited";
        log.info("Kafka consumer subscribed — topic={}, groupId={}, fromBeginning={}, fromTimestamp={}, toTimestamp={}, maxMessages={}",
                config.getTopic(), config.getGroupId(), config.isFromBeginning(),
                fromTsLabel, toTsLabel, maxMsgLabel);
    }

    /**
     * Creates a {@link ConsumerRebalanceListener} that delegates partition-assigned
     * handling to the given callback; partition-revoked is a no-op.
     */
    private static ConsumerRebalanceListener rebalanceListener(
            java.util.function.Consumer<Collection<TopicPartition>> onAssigned) {
        return new ConsumerRebalanceListener() {
            @Override
            public void onPartitionsRevoked(Collection<TopicPartition> partitions) {
                // No action needed on partition revocation
            }

            @Override
            public void onPartitionsAssigned(Collection<TopicPartition> partitions) {
                onAssigned.accept(partitions);
            }
        };
    }

    /**
     * Seeks all assigned partitions to the earliest offset whose timestamp is &ge; the
     * given epoch millis. Partitions with no matching offset are seeked to the end.
     */
    private void seekToTimestamp(Collection<TopicPartition> partitions, long timestampMs) {
        Map<TopicPartition, Long> timestampQuery = new HashMap<>();
        for (TopicPartition tp : partitions) {
            timestampQuery.put(tp, timestampMs);
        }
        Map<TopicPartition, OffsetAndTimestamp> offsets = consumer.offsetsForTimes(timestampQuery);
        for (TopicPartition tp : partitions) {
            OffsetAndTimestamp ot = offsets.get(tp);
            if (ot != null) {
                log.info("Seeking partition {} to offset {} (timestamp={})",
                        tp, ot.offset(), ot.timestamp());
                consumer.seek(tp, ot.offset());
            } else {
                log.info("No messages at or after timestamp {} for partition {}, seeking to end",
                        timestampMs, tp);
                consumer.seekToEnd(Collections.singletonList(tp));
            }
        }
    }

    @Override
    public List<Map<String, String>> nextChunk() throws IOException {
        if (exhausted) {
            return Collections.emptyList();
        }

        long remaining = computeRemaining();
        if (remaining <= 0) {
            exhausted = true;
            return Collections.emptyList();
        }

        int needed = (int) Math.min(batchSize, remaining);
        List<Map<String, String>> batch = pollBatch(needed);

        totalRowsRead += batch.size();
        if (!batch.isEmpty()) {
            consumer.commitSync();
            log.debug("Kafka chunk consumed — rows={}, totalSoFar={}", batch.size(), totalRowsRead);
        }

        return batch;
    }

    /**
     * Computes how many more messages can be consumed before hitting the limit.
     */
    private long computeRemaining() {
        return config.hasMessageLimit()
                ? config.getMaxMessages() - totalRowsRead
                : Long.MAX_VALUE;
    }

    /**
     * Polls the Kafka topic in a loop until {@code needed} rows are collected
     * or two consecutive empty polls signal the topic is exhausted.
     */
    private List<Map<String, String>> pollBatch(int needed) {
        List<Map<String, String>> batch = new ArrayList<>(needed);
        int consecutiveEmptyPolls = 0;

        while (batch.size() < needed && consecutiveEmptyPolls < 2) {
            ConsumerRecords<String, String> records =
                    consumer.poll(Duration.ofMillis(config.getPollTimeoutMs()));

            if (records.isEmpty()) {
                consecutiveEmptyPolls++;
            } else {
                consecutiveEmptyPolls = 0;
                appendParsedRecords(batch, records, needed);
            }
        }

        if (consecutiveEmptyPolls >= 2) {
            exhausted = true;
        }
        return batch;
    }

    /**
     * Parses and appends Kafka records to the batch until the batch is full.
     * When a {@code toTimestamp} filter is configured, records whose Kafka timestamp
     * exceeds the cutoff are skipped and consumption is marked as exhausted.
     */
    private void appendParsedRecords(List<Map<String, String>> batch,
                                     ConsumerRecords<String, String> records, int needed) {
        for (ConsumerRecord<String, String> consumerRecord : records) {
            if (batch.size() >= needed) {
                return;
            }
            if (toTimestampMs > 0 && consumerRecord.timestamp() > toTimestampMs) {
                log.debug("Record timestamp {} exceeds toTimestamp cutoff {}, marking exhausted",
                        consumerRecord.timestamp(), toTimestampMs);
                exhausted = true;
                return;
            }
            Map<String, String> row = parseRecord(consumerRecord);
            if (!row.isEmpty()) {
                batch.add(row);
            }
        }
    }

    @Override
    public long getTotalRowsRead() {
        return totalRowsRead;
    }

    @Override
    public void close() {
        consumer.close();
        log.info("Kafka consumer closed — topic={}, totalRowsRead={}", config.getTopic(), totalRowsRead);
    }

    /**
     * Parses a single Kafka record value (JSON) into a flat {@code Map<String, String>}.
     * Supports both envelope-wrapped and flat JSON formats.
     *
     * @return parsed row, or an empty map if the record cannot be parsed
     */
    private Map<String, String> parseRecord(ConsumerRecord<String, String> consumerRecord) {
        try {
            Map<String, Object> json = objectMapper.readValue(consumerRecord.value(), MAP_TYPE_REF);
            return unwrapAndFlatten(json);
        } catch (JsonProcessingException | ClassCastException ex) {
            log.warn("Skipping unparseable Kafka record — offset={}, partition={}",
                    consumerRecord.offset(), consumerRecord.partition(), ex);
            return Collections.emptyMap();
        }
    }

    /**
     * Unwraps an envelope if present ({@code eventType} + {@code data} structure),
     * then flattens all values to strings for downstream processing.
     */
    @SuppressWarnings("unchecked")
    private Map<String, String> unwrapAndFlatten(Map<String, Object> json) {
        Object dataField = json.get(Constants.DATA_FIELD);
        Map<String, Object> dataMap = (dataField instanceof Map<?, ?> rawMap
                && json.containsKey(Constants.EVENT_TYPE_FIELD))
                ? (Map<String, Object>) rawMap
                : json;

        Map<String, String> row = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : dataMap.entrySet()) {
            Object val = entry.getValue();
            row.put(entry.getKey(), val != null ? val.toString() : null);
        }
        return row;
    }

    /**
     * Creates a Kafka consumer configured for the current migration job.
     */
    private KafkaConsumer<String, String> createConsumer(String bootstrapServers) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, config.getGroupId());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                config.isFromBeginning() ? "earliest" : "latest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, Math.min(batchSize, 10_000));

        return new KafkaConsumer<>(props);
    }
}
