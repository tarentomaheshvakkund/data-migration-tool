package com.tools.datamigration.core.domain;

/**
 * Supported source databases for the table-export feature.
 */
public enum ExportSourceType {
    POSTGRESQL,
    CASSANDRA,
    JDBC
}
