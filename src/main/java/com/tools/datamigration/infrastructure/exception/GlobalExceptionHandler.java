package com.tools.datamigration.infrastructure.exception;

import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.util.Constants;
import com.tools.datamigration.infrastructure.shared.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.io.IOException;
import java.util.stream.Collectors;

/**
 * Centralized exception handler that maps all application exceptions to the
 * standardized {@link ApiResponse} structure with appropriate HTTP status codes.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final String MISSING_FILE_PART_PREFIX = "Missing required file part: ";
    private static final String MISSING_PARAM_PREFIX = "Missing required parameter: ";
    private static final String MALFORMED_BODY_MSG = "Request body is missing or malformed";

    /**
     * Handles missing required request parameters with a 400 Bad Request.
     *
     * @param ex the MissingServletRequestParameterException
     * @return 400 response
     */
    @ExceptionHandler({MissingServletRequestParameterException.class, MissingServletRequestPartException.class})
    public ResponseEntity<ApiResponse<Void>> handleMissingParam(Exception ex) {
        String msg = (ex instanceof MissingServletRequestPartException msrpe)
                ? MISSING_FILE_PART_PREFIX + msrpe.getRequestPartName()
                : MISSING_PARAM_PREFIX + ((MissingServletRequestParameterException) ex).getParameterName();
        log.warn("Missing required request input — {}", ex.getMessage());
        return ResponseEntity
                .badRequest()
                .body(ApiResponse.error(msg));
    }

    /**
     * Client disconnected while a streaming response (e.g. CSV export) was in progress.
     * This is not an application error — just log at DEBUG and return nothing
     * (the response is already committed and cannot accept a body).
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleClientDisconnect(AsyncRequestNotUsableException ex) {
        log.debug("Client disconnected during async streaming — {}", ex.getMessage());
    }

    /**
     * Handles I/O failures reading uploaded files (e.g. truncated multipart stream).
     * Broken-pipe / connection-reset errors during streaming are swallowed silently
     * because the response is already committed.
     *
     * @param ex the IOException
     * @return 500 response with sanitized message, or nothing if the pipe is broken
     */
    @ExceptionHandler(IOException.class)
    public ResponseEntity<ApiResponse<Void>> handleIoException(IOException ex) {
        String msg = ex.getMessage() != null ? ex.getMessage().toLowerCase() : "";
        if (msg.contains("connection reset") || msg.contains("broken pipe") || msg.contains("disconnected")) {
            log.debug("Client disconnected during I/O — {}", ex.getMessage());
            return null;
        }
        log.error("I/O error during request processing — {}", ex.getMessage(), ex);
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error(Constants.FILE_READ_ERROR_MSG));
    }

    /**
     * Handles template validation and illegal-argument errors with a 400 Bad Request.
     * These are caller errors — the message is safe to expose.
     *
     * @param ex the IllegalArgumentException
     * @return 400 response
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException ex) {
        log.warn("Bad request — {}", ex.getMessage());
        return ResponseEntity
                .badRequest()
                .body(ApiResponse.error(ex.getMessage()));
    }

    /**
     * Handles migration execution failures with a 500 Internal Server Error.
     * The message is included because it is already sanitized by the adapter layer.
     *
     * @param ex the MigrationException
     * @return 500 response
     */
    @ExceptionHandler(MigrationException.class)
    public ResponseEntity<ApiResponse<Void>> handleMigrationException(MigrationException ex) {
        log.error("Migration execution error — {}", ex.getMessage(), ex);
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error(Constants.MIGRATION_FAILED_MSG));
    }

    /**
     * Handles unsupported media type errors with a 415 response.
     *
     * @param ex the HttpMediaTypeNotSupportedException
     * @return 415 response
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException ex) {
        log.warn("Unsupported media type — {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ApiResponse.error(ex.getMessage()));
    }

    /**
     * Catch-all handler for any unhandled exception. Returns 500 without
     * leaking internal stack details to the client.
     *
     * @param ex the unhandled exception
     * @return 500 response with generic message
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleGenericException(Exception ex) {
        log.error("Unexpected error during request processing", ex);
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error(Constants.UNEXPECTED_ERROR_MSG));
    }

    /**
     * Handles malformed or missing JSON request body with a 400 Bad Request.
     *
     * @param ex the HttpMessageNotReadableException
     * @return 400 response
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        log.warn("Unreadable request body — {}", ex.getMessage());
        return ResponseEntity.badRequest().body(ApiResponse.error(MALFORMED_BODY_MSG));
    }

    /**
     * Handles {@code @Valid} / {@code @Validated} bean validation failures with a 400 Bad Request.
     * Collects all field error messages into a single comma-separated string.
     *
     * @param ex the MethodArgumentNotValidException
     * @return 400 response listing all validation violations
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .collect(Collectors.joining(", "));
        log.warn("Validation failed — {}", message);
        return ResponseEntity.badRequest().body(ApiResponse.error(message));
    }
}
