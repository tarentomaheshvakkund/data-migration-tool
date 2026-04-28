package com.tools.datamigration.core.domain;

import com.tools.datamigration.core.util.Constants;
import lombok.Getter;
import lombok.Setter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Runtime-configurable Kafka producer settings parsed from the YAML template.
 *
 * <p>Example YAML:
 * <pre>
 * kafka:
 *   topic: records-events
 *   keyField: id
 *   eventType: RECORD_CREATED
 *   wrapperFields:
 *     source: data-migration-tool
 *     version: "1.0"
 * </pre>
 *
 * <p>If {@code eventType} is set, each produced message is wrapped:
 * <pre>
 * {
 *   "eventType": "RECORD_CREATED",
 *   "source": "data-migration-tool",
 *   "version": "1.0",
 *   "timestamp": "2026-04-13T...",
 *   "data": { ...csv row fields... }
 * }
 * </pre>
 *
 * <p>If {@code eventType} is null, the raw CSV row (as JSON object) is sent directly.
 */
@Getter
@Setter
public class KafkaConfig {

    private String topic;
    private String keyField;
    private String eventType;
    private Map<String, String> wrapperFields = new LinkedHashMap<>();

    /**
     * Validates that required Kafka fields are present and safe.
     *
     * @throws IllegalArgumentException if topic is missing or contains invalid characters,
     *                                  or if wrapper fields exceed the allowed limit
     */
    public void validate() {
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException(Constants.KAFKA_TGT_TOPIC_REQUIRED);
        }
        if (!Constants.SAFE_TOPIC_PATTERN.matcher(topic).matches()) {
            throw new IllegalArgumentException(Constants.KAFKA_TGT_TOPIC_INVALID.formatted(topic));
        }
        if (wrapperFields.size() > Constants.MAX_WRAPPER_FIELDS) {
            throw new IllegalArgumentException(
                    Constants.KAFKA_WRAPPER_FIELDS_EXCEEDED.formatted(Constants.MAX_WRAPPER_FIELDS));
        }
    }

    /** Returns whether an event envelope should wrap each row. */
    public boolean hasEnvelope() {
        return eventType != null && !eventType.isBlank();
    }

    public Map<String, String> getWrapperFields() {
        return Collections.unmodifiableMap(wrapperFields);
    }

    public void setWrapperFields(Map<String, String> wrapperFields) {
        this.wrapperFields = wrapperFields != null ? new LinkedHashMap<>(wrapperFields) : new LinkedHashMap<>();
    }
}
