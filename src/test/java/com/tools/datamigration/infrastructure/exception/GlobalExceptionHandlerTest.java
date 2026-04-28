package com.tools.datamigration.infrastructure.exception;

import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.util.Constants;
import com.tools.datamigration.infrastructure.shared.ApiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void shouldReturnBadRequestForMissingParam() {
        MissingServletRequestParameterException ex =
                new MissingServletRequestParameterException("template", "String");

        ResponseEntity<ApiResponse<Void>> resp = handler.handleMissingParam(ex);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().success()).isFalse();
        assertThat(resp.getBody().message()).contains("template");
    }

    @Test
    void shouldReturnBadRequestForMissingPart() {
        MissingServletRequestPartException ex = new MissingServletRequestPartException("template");

        ResponseEntity<ApiResponse<Void>> resp = handler.handleMissingParam(ex);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(resp.getBody().message()).contains("template");
    }

    @Test
    void shouldSwallowClientDisconnect() {
        AsyncRequestNotUsableException ex = new AsyncRequestNotUsableException("client gone");
        assertThatCode(() -> handler.handleClientDisconnect(ex))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldReturnInternalServerErrorForGenericIoException() {
        IOException ex = new IOException("disk read failed");

        ResponseEntity<ApiResponse<Void>> resp = handler.handleIoException(ex);

        assertThat(resp).isNotNull();
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(resp.getBody().message()).isEqualTo(Constants.FILE_READ_ERROR_MSG);
    }

    @Test
    void shouldReturnNullForBrokenPipeIoException() {
        IOException ex = new IOException("Broken pipe");

        ResponseEntity<ApiResponse<Void>> resp = handler.handleIoException(ex);

        assertThat(resp).isNull();
    }

    @Test
    void shouldReturnNullForConnectionResetIoException() {
        IOException ex = new IOException("Connection reset by peer");

        ResponseEntity<ApiResponse<Void>> resp = handler.handleIoException(ex);

        assertThat(resp).isNull();
    }

    @Test
    void shouldHandleIoExceptionWithNullMessage() {
        IOException ex = new IOException();

        ResponseEntity<ApiResponse<Void>> resp = handler.handleIoException(ex);

        assertThat(resp).isNotNull();
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    void shouldReturnBadRequestForIllegalArgument() {
        IllegalArgumentException ex = new IllegalArgumentException("bad template");

        ResponseEntity<ApiResponse<Void>> resp = handler.handleIllegalArgument(ex);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(resp.getBody().message()).isEqualTo("bad template");
    }

    @Test
    void shouldReturnInternalServerErrorForMigrationException() {
        MigrationException ex = new MigrationException("pipeline failed");

        ResponseEntity<ApiResponse<Void>> resp = handler.handleMigrationException(ex);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(resp.getBody().message()).isEqualTo(Constants.MIGRATION_FAILED_MSG);
    }

    @Test
    void shouldReturnUnsupportedMediaType() {
        HttpMediaTypeNotSupportedException ex =
                new HttpMediaTypeNotSupportedException("application/xml");

        ResponseEntity<ApiResponse<Void>> resp = handler.handleMediaTypeNotSupported(ex);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(resp.getBody().success()).isFalse();
    }

    @Test
    void shouldReturnInternalServerErrorForUnhandledException() {
        Exception ex = new RuntimeException("something broke");

        ResponseEntity<ApiResponse<Void>> resp = handler.handleGenericException(ex);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(resp.getBody().message()).isEqualTo(Constants.UNEXPECTED_ERROR_MSG);
    }
}
