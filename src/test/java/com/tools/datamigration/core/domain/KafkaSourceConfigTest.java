package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaSourceConfigTest {

    private static final String VALID_TOPIC = "records-events";

    private KafkaSourceConfig newValidConfig() {
        KafkaSourceConfig cfg = new KafkaSourceConfig();
        cfg.setTopic(VALID_TOPIC);
        return cfg;
    }

    @Test
    void shouldAcceptValidConfig() {
        assertThatCode(() -> newValidConfig().validate()).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void shouldRejectBlankTopic(String topic) {
        KafkaSourceConfig cfg = newValidConfig();
        cfg.setTopic(topic);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad topic", "weird$"})
    void shouldRejectInvalidTopic(String topic) {
        KafkaSourceConfig cfg = newValidConfig();
        cfg.setTopic(topic);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(topic);
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, 60_001L, 999_999L})
    void shouldRejectInvalidPollTimeout(long pollTimeoutMs) {
        KafkaSourceConfig cfg = newValidConfig();
        cfg.setPollTimeoutMs(pollTimeoutMs);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("pollTimeoutMs");
    }

    @Test
    void shouldRejectFromAfterToTimestamp() {
        KafkaSourceConfig cfg = newValidConfig();
        cfg.setFromTimestamp("2025-04-10");
        cfg.setToTimestamp("2025-04-01");
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be after");
    }

    @Test
    void shouldAcceptEqualFromAndToWhenOrdered() {
        KafkaSourceConfig cfg = newValidConfig();
        cfg.setFromTimestamp("2025-04-01");
        cfg.setToTimestamp("2025-04-10");
        assertThatCode(cfg::validate).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectMalformedTimestamp() {
        KafkaSourceConfig cfg = newValidConfig();
        cfg.setFromTimestamp("not-a-date");
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fromTimestamp");
    }

    @Test
    void shouldParseIsoDateAsStartOfDay() {
        KafkaSourceConfig cfg = newValidConfig();
        cfg.setFromTimestamp("2025-04-01");
        long epoch = cfg.getFromTimestampEpochMs();
        assertThat(epoch).isEqualTo(1743465600000L);
    }

    @Test
    void shouldTreatDateOnlyToTimestampAsEndOfDay() {
        KafkaSourceConfig cfg = newValidConfig();
        cfg.setToTimestamp("2025-04-01");
        long epoch = cfg.getToTimestampEpochMs();
        assertThat(epoch).isGreaterThan(1743465600000L);
    }

    @Test
    void shouldReportFlags() {
        KafkaSourceConfig cfg = newValidConfig();
        assertThat(cfg.hasFromTimestamp()).isFalse();
        assertThat(cfg.hasToTimestamp()).isFalse();
        assertThat(cfg.hasMessageLimit()).isFalse();

        cfg.setFromTimestamp("2025-04-01");
        cfg.setToTimestamp("2025-04-02");
        cfg.setMaxMessages(100);
        assertThat(cfg.hasFromTimestamp()).isTrue();
        assertThat(cfg.hasToTimestamp()).isTrue();
        assertThat(cfg.hasMessageLimit()).isTrue();
    }
}
