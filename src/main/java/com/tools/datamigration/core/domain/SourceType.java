package com.tools.datamigration.core.domain;

/**
 * Where migration data is read from.
 *
 * <p>Determines which {@link com.tools.datamigration.core.port.driven.DataSourcePort}
 * adapter is created by the controller at runtime.
 */
public enum SourceType {

    /** Read from an uploaded CSV file (default). */
    CSV,

    /** Consume events from a Kafka topic. */
    KAFKA
}
