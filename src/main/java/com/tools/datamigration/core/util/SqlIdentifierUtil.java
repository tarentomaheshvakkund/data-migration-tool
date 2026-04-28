package com.tools.datamigration.core.util;

/**
 * Validates SQL identifier names (table names, column names) before they are
 * interpolated into dynamically-built SQL strings.
 *
 * <p>Prevents SQL injection via the migration template (OWASP A03 – Injection).
 * Even though identifiers are double-quoted in the generated SQL, a name containing
 * {@code "} could still break out of the quoting. This strict allowlist eliminates
 * that attack surface entirely.
 *
 * <p>Allowed pattern: starts with a letter or underscore, followed by letters,
 * digits, or underscores — i.e. {@code ^[a-zA-Z_][a-zA-Z0-9_]*$}.
 */
public final class SqlIdentifierUtil {

    private SqlIdentifierUtil() {
    }

    /**
     * Validates that {@code identifier} is a safe SQL identifier.
     *
     * @param identifier the table or column name to validate
     * @param context    short description for the error message (e.g. "tableName")
     * @throws IllegalArgumentException if the identifier is null, blank, or contains
     *                                  characters outside the safe allowlist
     */
    public static void validate(String identifier, String context) {
        if (identifier == null || identifier.isBlank()) {
            throw new IllegalArgumentException(
                    Constants.SQL_ID_BLANK.formatted(context));
        }
        if (!Constants.SAFE_SQL_IDENTIFIER_PATTERN.matcher(identifier).matches()) {
            throw new IllegalArgumentException(
                    Constants.SQL_ID_INVALID.formatted(context, identifier));
        }
    }
}
