package com.tools.datamigration.adapter.driven.audit;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.core.domain.AuditEvent;
import com.tools.datamigration.core.port.driven.AuditLogger;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * SLF4J/Logback-backed implementation of {@link AuditLogger}.
 *
 * <p>Writes a single JSON line per event to a dedicated logger named {@code AUDIT}.
 * That logger is configured in {@code logback-spring.xml} with an
 * {@code AsyncAppender} → file appender, so the migration thread completes the
 * call in microseconds and the JSONL is flushed to disk by a background thread.
 *
 * <p>Disabled entirely via {@code migration.audit.enabled=false}.
 */
@Slf4j
@Component
public class Slf4jAuditLogger implements AuditLogger {

    /** Dedicated logger name — routed to the file appender by Logback config. */
    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");

    private final ObjectMapper objectMapper;
    private final boolean enabled;

    public Slf4jAuditLogger(ObjectMapper objectMapper,
                            @Value("${migration.audit.enabled:true}") boolean enabled) {
        // Reuse the Spring-configured ObjectMapper but drop nulls so each event line stays compact.
        this.objectMapper = objectMapper.copy()
                .setSerializationInclusion(JsonInclude.Include.NON_NULL);
        this.enabled = enabled;
    }

    @Override
    public void log(AuditEvent event) {
        if (!enabled || event == null) return;
        if (!AUDIT.isInfoEnabled()) return;
        try {
            AUDIT.info(objectMapper.writeValueAsString(event));
        } catch (JsonProcessingException ex) {
            // Auditing must never break a migration — degrade silently with a warning.
            log.warn("Failed to serialize audit event {}: {}", event.event(), ex.getMessage());
        }
    }
}
