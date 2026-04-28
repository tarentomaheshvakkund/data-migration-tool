package com.tools.datamigration.core.domain;

/**
 * Immutable result of a single migration job execution.
 */
public record MigrationResult(
        String tableName,
        String operation,
        long totalRowsRead,
        long rowsInserted,
        long rowsUpdated,
        long rowsFailed,
        long elapsedMillis,
        String elapsedTime
) {

    /**
     * Factory method that computes the human-readable elapsed time string.
     *
     * @param tableName     target table
     * @param operation     DML operation name
     * @param totalRowsRead total rows consumed from the source
     * @param rowsInserted  rows inserted (0 for UPDATE)
     * @param rowsUpdated   rows updated (0 for INSERT)
     * @param rowsFailed    rows that failed
     * @param elapsedMillis wall-clock time in milliseconds
     * @return populated {@link MigrationResult}
     */
    public static MigrationResult of(
            String tableName,
            String operation,
            long totalRowsRead,
            long rowsInserted,
            long rowsUpdated,
            long rowsFailed,
            long elapsedMillis) {

        return new MigrationResult(
                tableName, operation,
                totalRowsRead, rowsInserted, rowsUpdated, rowsFailed,
                elapsedMillis, formatElapsed(elapsedMillis));
    }

    private static String formatElapsed(long millis) {
        long minutes = millis / 60_000;
        long seconds = (millis % 60_000) / 1_000;
        long ms      = millis % 1_000;
        if (minutes > 0) return "%dm %ds %dms".formatted(minutes, seconds, ms);
        if (seconds > 0) return "%ds %dms".formatted(seconds, ms);
        return "%dms".formatted(ms);
    }
}
