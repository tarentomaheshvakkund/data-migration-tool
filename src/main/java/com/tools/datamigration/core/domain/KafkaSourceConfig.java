package com.tools.datamigration.core.domain;

import com.tools.datamigration.core.util.Constants;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * Runtime-configurable Kafka consumer settings parsed from the YAML template.
 *
 * <p>Used when {@code sourceType} is {@link SourceType#KAFKA} to consume
 * messages from a Kafka topic and feed them into the migration pipeline.
 *
 * <p>Example YAML:
 * <pre>
 * kafkaSource:
 *   topic: records-events
 *   groupId: data-migration-consumer
 *   maxMessages: 1000000
 *   pollTimeoutMs: 5000
 *   fromBeginning: true
 * </pre>
 */
@Getter
@Setter
public class KafkaSourceConfig {

    /** Topic to consume from (required). */
    private String topic;

    /** Consumer group ID. Defaults to {@code data-migration-consumer}. */
    private String groupId = Constants.DEFAULT_CONSUMER_GROUP_ID;

    /**
     * Maximum number of messages to consume before stopping.
     * Zero or negative means consume until no more messages are available.
     */
    private long maxMessages = 0;

    /** Kafka consumer poll timeout in milliseconds. Default: 5000. */
    private long pollTimeoutMs = 5_000;

    /** Whether to consume from the earliest offset. Default: true. */
    private boolean fromBeginning = true;

    /**
     * Start consuming from this timestamp (inclusive).
     * Accepts ISO-8601 date ({@code 2025-04-01}) or datetime ({@code 2025-04-01T10:30:00}).
     * When set, overrides {@code fromBeginning} — the consumer seeks to the earliest offset
     * whose timestamp is &ge; this value.
     */
    private String fromTimestamp;

    /**
     * Stop consuming after this timestamp (inclusive).
     * Accepts ISO-8601 date ({@code 2025-04-10}) or datetime ({@code 2025-04-10T23:59:59}).
     * Records with a Kafka timestamp beyond this value are skipped and consumption ends.
     * A date without time is treated as end-of-day ({@code 23:59:59.999999999}).
     */
    private String toTimestamp;

    /**
     * Validates that required Kafka source fields are present and safe.
     *
     * @throws IllegalArgumentException if topic is missing or contains invalid characters
     */
    public void validate() {
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException(Constants.KAFKA_SRC_TOPIC_REQUIRED);
        }
        if (!Constants.SAFE_TOPIC_PATTERN.matcher(topic).matches()) {
            throw new IllegalArgumentException(Constants.KAFKA_SRC_TOPIC_INVALID.formatted(topic));
        }
        if (pollTimeoutMs <= 0 || pollTimeoutMs > Constants.MAX_POLL_TIMEOUT_MS) {
            throw new IllegalArgumentException(
                    Constants.KAFKA_SRC_POLL_TIMEOUT_INVALID
                            .formatted(Constants.MAX_POLL_TIMEOUT_MS, pollTimeoutMs));
        }
        validateTimestamps();
    }

    /** Validates that timestamp strings are well-formed and logically ordered. */
    private void validateTimestamps() {
        long fromMs = hasFromTimestamp()
                ? parseToDateTime(fromTimestamp, "kafkaSource.fromTimestamp").toInstant(ZoneOffset.UTC).toEpochMilli()
                : Long.MIN_VALUE;
        long toMs = hasToTimestamp()
                ? toEndOfDay(parseToDateTime(toTimestamp, "kafkaSource.toTimestamp")).toInstant(ZoneOffset.UTC).toEpochMilli()
                : Long.MAX_VALUE;
        if (fromMs > toMs) {
            throw new IllegalArgumentException(
                    Constants.KAFKA_SRC_TIMESTAMP_ORDER_INVALID.formatted(fromTimestamp, toTimestamp));
        }
    }

    /** Whether a from-timestamp filter is configured. */
    public boolean hasFromTimestamp() {
        return fromTimestamp != null && !fromTimestamp.isBlank();
    }

    /** Whether a to-timestamp filter is configured. */
    public boolean hasToTimestamp() {
        return toTimestamp != null && !toTimestamp.isBlank();
    }

    /**
     * Returns the from-timestamp as epoch milliseconds (UTC).
     * A date without time is treated as start-of-day ({@code 00:00:00}).
     */
    public long getFromTimestampEpochMs() {
        return parseToDateTime(fromTimestamp, "kafkaSource.fromTimestamp")
                .toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    /**
     * Returns the to-timestamp as epoch milliseconds (UTC).
     * A date without time is treated as end-of-day ({@code 23:59:59.999999999}).
     */
    public long getToTimestampEpochMs() {
        return toEndOfDay(parseToDateTime(toTimestamp, "kafkaSource.toTimestamp"))
                .toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    /**
     * Parses an ISO-8601 date ({@code yyyy-MM-dd}) or datetime ({@code yyyy-MM-ddTHH:mm:ss})
     * into a {@link LocalDateTime}. A date-only value is treated as start-of-day.
     */
    private static LocalDateTime parseToDateTime(String value, String fieldName) {
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException ignored) {
            // Not a datetime — fall through to try date-only
        }
        try {
            return LocalDate.parse(value).atStartOfDay();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(
                    Constants.TIMESTAMP_FORMAT_INVALID.formatted(fieldName, value));
        }
    }

    /**
     * If the datetime falls exactly at start-of-day (00:00:00), shifts it to
     * end-of-day (23:59:59.999999999) so that a date-only toTimestamp includes
     * the entire day. An explicit time is left unchanged.
     */
    private static LocalDateTime toEndOfDay(LocalDateTime dateTime) {
        return dateTime.toLocalTime().equals(LocalTime.MIDNIGHT)
                ? dateTime.with(LocalTime.of(23, 59, 59, 999_999_999))
                : dateTime;
    }

    /** Whether a message limit is configured. */
    public boolean hasMessageLimit() {
        return maxMessages > 0;
    }
}
