package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisConfigTest {

    private static final String VALID_KEY_PATTERN = "records:{id}";

    private RedisConfig newValidConfig() {
        RedisConfig cfg = new RedisConfig();
        cfg.setKeyPattern(VALID_KEY_PATTERN);
        return cfg;
    }

    @Test
    void shouldAcceptValidConfig() {
        assertThatCode(() -> newValidConfig().validate()).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void shouldRejectBlankKeyPattern(String pattern) {
        RedisConfig cfg = newValidConfig();
        cfg.setKeyPattern(pattern);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("keyPattern");
    }

    @Test
    void shouldRejectNullKeyPattern() {
        RedisConfig cfg = newValidConfig();
        cfg.setKeyPattern(null);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void shouldRejectBlankHost(String host) {
        RedisConfig cfg = newValidConfig();
        cfg.setHost(host);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("host");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 65536, 999999})
    void shouldRejectInvalidPort(int port) {
        RedisConfig cfg = newValidConfig();
        cfg.setPort(port);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(String.valueOf(port));
    }

    @Test
    void shouldDefaultValues() {
        RedisConfig cfg = new RedisConfig();
        assertThat(cfg.getHost()).isEqualTo("localhost");
        assertThat(cfg.getPort()).isEqualTo(6379);
        assertThat(cfg.getClientType()).isEqualTo(RedisClientType.LETTUCE);
        assertThat(cfg.getPipelineFlushSize()).isEqualTo(1000);
        assertThat(cfg.getTtlSeconds()).isZero();
    }
}
