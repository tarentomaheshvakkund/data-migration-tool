package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CassandraConfigTest {

    private static final String VALID_CONTACT_POINT = "localhost:9042";
    private static final String VALID_KEYSPACE = "my_keyspace";

    private CassandraConfig newValidConfig() {
        CassandraConfig cfg = new CassandraConfig();
        cfg.setContactPoints(List.of(VALID_CONTACT_POINT));
        cfg.setKeyspace(VALID_KEYSPACE);
        return cfg;
    }

    @Test
    void shouldAcceptValidConfig() {
        CassandraConfig cfg = newValidConfig();
        assertThatCode(cfg::validate).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectEmptyContactPoints() {
        CassandraConfig cfg = newValidConfig();
        cfg.setContactPoints(List.of());
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("contactPoints");
    }

    @Test
    void shouldRejectNullContactPoints() {
        CassandraConfig cfg = newValidConfig();
        cfg.setContactPoints(null);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("contactPoints");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void shouldRejectBlankKeyspace(String keyspace) {
        CassandraConfig cfg = newValidConfig();
        cfg.setKeyspace(keyspace);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("keyspace");
    }

    @Test
    void shouldRejectNullKeyspace() {
        CassandraConfig cfg = newValidConfig();
        cfg.setKeyspace(null);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad-name", "space name", "1starts_with_digit", "weird;thing"})
    void shouldRejectInvalidKeyspaceCharacters(String keyspace) {
        CassandraConfig cfg = newValidConfig();
        cfg.setKeyspace(keyspace);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(keyspace);
    }

    @Test
    void shouldDefaultLocalDatacenter() {
        assertThat(new CassandraConfig().getLocalDatacenter()).isEqualTo("datacenter1");
    }
}
