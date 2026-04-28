package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationExceptionTest {

    @Test
    void shouldPreserveMessage() {
        MigrationException ex = new MigrationException("boom");
        assertThat(ex.getMessage()).isEqualTo("boom");
        assertThat(ex.getCause()).isNull();
    }

    @Test
    void shouldWrapCause() {
        RuntimeException cause = new RuntimeException("root");
        MigrationException ex = new MigrationException("wrapped", cause);
        assertThat(ex.getMessage()).isEqualTo("wrapped");
        assertThat(ex.getCause()).isSameAs(cause);
    }
}
