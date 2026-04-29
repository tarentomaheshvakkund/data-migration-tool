package com.tools.datamigration.adapter.driven.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.core.domain.AuditEvent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;

class Slf4jAuditLoggerTest {

    @Test
    void doesNotThrowWhenEnabled() {
        Slf4jAuditLogger logger = new Slf4jAuditLogger(new ObjectMapper(), true);
        AuditEvent ev = new AuditEvent(AuditEvent.Type.JOB_STARTED, "j",
                "t", "DATABASE", "INSERT",
                null, null, null, null, null, null, null, null, null, null, null, null);
        assertThatCode(() -> logger.log(ev)).doesNotThrowAnyException();
    }

    @Test
    void doesNotThrowWhenDisabled() {
        Slf4jAuditLogger logger = new Slf4jAuditLogger(new ObjectMapper(), false);
        AuditEvent ev = new AuditEvent(AuditEvent.Type.JOB_COMPLETED, "j",
                null, null, null, null, null, null, null, null, null, null,
                10L, 10L, 0L, 5L, null);
        assertThatCode(() -> logger.log(ev)).doesNotThrowAnyException();
    }

    @Test
    void doesNotThrowOnNullEvent() {
        Slf4jAuditLogger logger = new Slf4jAuditLogger(new ObjectMapper(), true);
        assertThatCode(() -> logger.log(null)).doesNotThrowAnyException();
    }
}
