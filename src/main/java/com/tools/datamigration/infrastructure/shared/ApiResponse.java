package com.tools.datamigration.infrastructure.shared;

import java.time.Instant;

/**
 * Standardized API response envelope used across all endpoints.
 *
 * @param success   whether the operation completed successfully
 * @param message   human-readable summary of the outcome
 * @param data      response payload (nullable)
 * @param timestamp ISO-8601 timestamp of the response
 * @param <T>       type of the response payload
 */
public record ApiResponse<T>(boolean success, String message, T data, String timestamp) {

    /**
     * Creates a successful response with the given message and payload.
     *
     * @param message human-readable success message
     * @param data    response payload
     * @return successful {@link ApiResponse}
     */
    public static <T> ApiResponse<T> success(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString());
    }

    /**
     * Creates an error response with the given message and no payload.
     *
     * @param message human-readable error description
     * @return error {@link ApiResponse}
     */
    public static <T> ApiResponse<T> error(String message) {
        return new ApiResponse<>(false, message, null, Instant.now().toString());
    }
}
