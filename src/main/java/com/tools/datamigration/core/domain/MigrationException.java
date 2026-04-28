package com.tools.datamigration.core.domain;

/**
 * Typed exception for migration failures.
 *
 * <p>Using a specific exception type instead of generic {@link Exception}
 * makes error handling explicit at every layer (Sonar squid:S00112).
 */
public class MigrationException extends Exception {

    /**
     * Constructs a {@code MigrationException} with the given message.
     *
     * @param message human-readable description of the migration failure
     */
    public MigrationException(String message) {
        super(message);
    }

    /**
     * Constructs a {@code MigrationException} wrapping a lower-level cause.
     *
     * @param message human-readable description of the migration failure
     * @param cause   original exception that triggered the failure
     */
    public MigrationException(String message, Throwable cause) {
        super(message, cause);
    }
}
