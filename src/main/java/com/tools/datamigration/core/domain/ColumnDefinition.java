package com.tools.datamigration.core.domain;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

/**
 * Describes a single column mapping in a migration template.
 *
 * <p>Each entry maps a <b>sourceField</b> (CSV header, Kafka JSON key, API field, etc.)
 * to a <b>targetField</b> (DB column name, Kafka output key, etc.).
 *
 * <ul>
 *   <li>{@code sourceField} — the source field name to read from</li>
 *   <li>{@code targetField} — the target field name to write to</li>
 * </ul>
 *
 * <p>If only one is specified, the other defaults to the same value.
 * Backward-compatible aliases: {@code name} → {@code targetField}, {@code csvHeader} → {@code sourceField}.
 *
 * <p>Example YAML fragments:
 * <pre>
 * # Same name in source and target — only targetField needed
 * - targetField: email
 *   type: STRING
 *
 * # Different names in source and target
 * - sourceField: usr_first_name
 *   targetField: firstname
 *   type: STRING
 *
 * # Backward-compatible (name + csvHeader still work)
 * - name: email
 *   csvHeader: email_address
 *   type: STRING
 * </pre>
 */
@Setter
public class ColumnDefinition {

    /**
     * Target field name (DB column, Kafka output JSON key, etc.).
     * Accepts {@code targetField} or {@code name} in YAML.
     * Defaults to {@code sourceField} when not specified.
     */
    @JsonProperty("targetField")
    @JsonAlias("name")
    private String targetField;

    /**
     * Source field name to read data from (CSV header, Kafka JSON key, etc.).
     * Accepts {@code sourceField} or {@code csvHeader} in YAML.
     * Defaults to {@code targetField} when not specified.
     */
    @JsonProperty("sourceField")
    @JsonAlias("csvHeader")
    private String sourceField;

    /** Data type used to cast the raw string value before writing. */
    @Getter
    private ColumnType type = ColumnType.STRING;

    /**
     * Whether this column is part of the primary key.
     * Required for UPSERT / UPDATE operations to identify conflict targets.
     */
    @Getter
    @JsonProperty("primaryKey")
    private boolean primaryKey = false;

    /** Whether null / blank values are allowed for this column. */
    @Getter
    private boolean nullable = true;

    /** Returns the target field name. Falls back to {@code sourceField} if not set. */
    public String getTargetField() {
        return (targetField != null && !targetField.isBlank()) ? targetField : getSourceField();
    }

    /** Returns the source field name. Falls back to {@code targetField} if not set. */
    public String getSourceField() {
        return (sourceField != null && !sourceField.isBlank()) ? sourceField : targetField;
    }

    /** Backward-compatible alias for {@link #getTargetField()}. */
    public String getName() { return getTargetField(); }

    /** Backward-compatible alias for {@link #getSourceField()}. */
    public String getCsvHeader() { return getSourceField(); }
}
