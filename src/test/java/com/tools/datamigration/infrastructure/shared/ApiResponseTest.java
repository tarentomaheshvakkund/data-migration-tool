package com.tools.datamigration.infrastructure.shared;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    @Test
    void shouldCreateSuccessResponse() {
        ApiResponse<String> r = ApiResponse.success("ok", "payload");
        assertThat(r.success()).isTrue();
        assertThat(r.message()).isEqualTo("ok");
        assertThat(r.data()).isEqualTo("payload");
        assertThat(r.timestamp()).isNotBlank();
    }

    @Test
    void shouldCreateErrorResponse() {
        ApiResponse<String> r = ApiResponse.error("boom");
        assertThat(r.success()).isFalse();
        assertThat(r.message()).isEqualTo("boom");
        assertThat(r.data()).isNull();
        assertThat(r.timestamp()).isNotBlank();
    }
}
