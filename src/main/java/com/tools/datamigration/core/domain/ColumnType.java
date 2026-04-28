package com.tools.datamigration.core.domain;

/**
 * Supported column data types for a migration template.
 * The engine uses this to cast raw CSV string values to the
 * correct JDBC parameter type before writing to the database.
 */
public enum ColumnType {
    STRING,
    UUID,
    INTEGER,
    LONG,
    DOUBLE,
    BOOLEAN,
    TIMESTAMP,
    DATE,
    JSON,
    LIST,
    SET
}
