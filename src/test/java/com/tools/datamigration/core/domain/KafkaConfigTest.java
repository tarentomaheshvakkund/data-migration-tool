package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaConfigTest {

    private static final String VALID_TOPIC = "records-events";

    private KafkaConfig newValidConfig() {
        KafkaConfig cfg = new KafkaConfig();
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
        KafkaConfig cfg = newValidConfig();
        cfg.setTopic(topic);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("topic");
    }

    @Test
    void shouldRejectNullTopic() {
        KafkaConfig cfg = newValidConfig();
        cfg.setTopic(null);
        assertThatThrownBy(cfg::validate).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad topic", "bad;topic", "topic$"})
    void shouldRejectInvalidTopicCharacters(String topic) {
        KafkaConfig cfg = newValidConfig();
        cfg.setTopic(topic);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(topic);
    }

    @Test
    void shouldRejectTooManyWrapperFields() {
        KafkaConfig cfg = newValidConfig();
        Map<String, String> wrappers = new HashMap<>();
        for (int i = 0; i < 25; i++) {
            wrappers.put("k" + i, "v" + i);
        }
        cfg.setWrapperFields(wrappers);
        assertThatThrownBy(cfg::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("wrapperFields");
    }

    @Test
    void shouldReportEnvelopePresence() {
        KafkaConfig cfg = newValidConfig();
        assertThat(cfg.hasEnvelope()).isFalse();
        cfg.setEventType("RECORD_CREATED");
        assertThat(cfg.hasEnvelope()).isTrue();
    }

    @Test
    void shouldReturnUnmodifiableWrapperFields() {
        KafkaConfig cfg = newValidConfig();
        cfg.setWrapperFields(Map.of("a", "b"));
        Map<String, String> view = cfg.getWrapperFields();
        assertThatThrownBy(() -> view.put("x", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void shouldHandleNullWrapperFields() {
        KafkaConfig cfg = newValidConfig();
        cfg.setWrapperFields(null);
        assertThat(cfg.getWrapperFields()).isEmpty();
    }
}
