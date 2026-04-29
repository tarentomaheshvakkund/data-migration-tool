package com.tools.datamigration.core.port.driven;

import com.tools.datamigration.core.domain.AuditEvent;

/**
 * Outbound port for emitting structured migration audit records.
 *
 * <p>Implementations must be non-blocking on the caller's thread — either by
 * routing through an async logger appender or by enqueueing onto a background
 * writer. The migration hot path must never wait on audit I/O.
 */
public interface AuditLogger {

    /** Emits a single audit event. Must not throw. Must not block significantly. */
    void log(AuditEvent event);
}
