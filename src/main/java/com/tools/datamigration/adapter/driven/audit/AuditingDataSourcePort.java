package com.tools.datamigration.adapter.driven.audit;

import com.tools.datamigration.core.domain.AuditEvent;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.port.driven.AuditLogger;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Decorator around a {@link DataSourcePort} that emits one rich
 * {@link AuditEvent.Type#CHUNK} record for every batch handed to the writer.
 *
 * <p>Each event captures:
 * <ul>
 *   <li>{@code chunkSeq}, {@code chunkSize} — position and size of the chunk</li>
 *   <li>{@code firstPk}, {@code lastPk} — endpoints (composite PKs joined with {@code |})</li>
 *   <li>{@code pkSamples} — a configurable number of evenly-spaced PKs across the chunk</li>
 *   <li>{@code checksum} — short SHA-256 of all PKs in the chunk; reproducible across runs,
 *       so two migrations of the same source produce identical checksums per chunk</li>
 *   <li>{@code chunkIntervalMs} — wall-clock time since the previous chunk was returned;
 *       a close approximation of how long the writer took to process the previous chunk</li>
 *   <li>{@code cumulativeRows} — running total of rows consumed</li>
 * </ul>
 *
 * <p>The wrapper is transparent: it never buffers, copies, or transforms rows.
 * Per-row overhead is bounded — only PKs are touched, and the full digest covers
 * all PKs for chunk-integrity verification.
 */
public class AuditingDataSourcePort implements DataSourcePort {

    private static final Logger log = LoggerFactory.getLogger(AuditingDataSourcePort.class);

    private static final int MIN_SAMPLE_COUNT = 2;
    private static final int CHECKSUM_PREFIX_LENGTH = 16;
    private static final char PK_SEPARATOR = '|';

    private final DataSourcePort delegate;
    private final AuditLogger auditLogger;
    private final String jobId;
    private final List<String> primaryKeyFields;
    private final int sampleCount;

    private int chunkSeq;
    private long lastChunkAtMillis;

    /**
     * Wraps {@code delegate} to emit a structured audit event after each chunk is read.
     *
     * <p>PK fields are resolved from {@code template} source field names because chunks
     * remain keyed by source headers before the write adapter renames them to target fields.
     *
     * @param delegate    underlying {@link DataSourcePort} providing raw chunks; must not be null
     * @param auditLogger audit sink that receives one {@link AuditEvent.Type#CHUNK} per chunk; must not be null
     * @param jobId       unique identifier for the migration job, included in every audit record; must not be null
     * @param template    parsed YAML migration template used to determine PK columns; must not be null
     * @param sampleCount desired number of evenly-spaced PK samples per chunk; clamped to a minimum of {@value MIN_SAMPLE_COUNT}
     */
    public AuditingDataSourcePort(DataSourcePort delegate,
                                  AuditLogger auditLogger,
                                  String jobId,
                                  MigrationTemplate template,
                                  int sampleCount) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.auditLogger = Objects.requireNonNull(auditLogger, "auditLogger must not be null");
        this.jobId = Objects.requireNonNull(jobId, "jobId must not be null");
        this.primaryKeyFields = resolveSourceKeyFields(
                Objects.requireNonNull(template, "template must not be null"));
        this.sampleCount = Math.max(MIN_SAMPLE_COUNT, sampleCount);
        this.lastChunkAtMillis = System.currentTimeMillis();
    }

    /**
     * Delegates to the underlying source and, when a non-empty chunk is returned,
     * emits a structured {@link AuditEvent.Type#CHUNK} event capturing PKs, checksum,
     * timing, and cumulative row count.
     *
     * @return the next chunk of rows, or an empty list when the source is exhausted
     * @throws IOException if the underlying source raises an I/O error
     */
    @Override
    public List<Map<String, String>> nextChunk() throws IOException {
        var chunk = delegate.nextChunk();
        if (chunk != null && !chunk.isEmpty()) {
            emitChunkAuditEvent(chunk);
        }
        return chunk;
    }

    /**
     * Returns the cumulative number of rows read so far from the underlying delegate.
     *
     * @return total rows consumed across all completed chunks
     */
    @Override
    public long getTotalRowsRead() {
        return delegate.getTotalRowsRead();
    }

    /**
     * Closes the underlying delegate data source, releasing all associated resources.
     *
     * @throws IOException if the delegate raises an I/O error during close
     */
    @Override
    public void close() throws IOException {
        delegate.close();
    }

    private void emitChunkAuditEvent(List<Map<String, String>> chunk) {
        long now = System.currentTimeMillis();
        chunkSeq++;
        var firstPk    = composePrimaryKey(chunk.get(0));
        var lastPk     = composePrimaryKey(chunk.get(chunk.size() - 1));
        var samples    = computeEvenlySpacedPkSamples(chunk);
        var checksum   = computeChunkChecksum(chunk);
        long cumulativeRows = delegate.getTotalRowsRead() + chunk.size();
        long intervalMs     = now - lastChunkAtMillis;

        auditLogger.log(new AuditEvent(
                AuditEvent.Type.CHUNK,
                jobId,
                null, null, null,
                chunkSeq,
                chunk.size(),
                firstPk,
                lastPk,
                samples,
                checksum,
                intervalMs,
                cumulativeRows,
                null, null, null, null));

        log.info("""
                [nextChunk] Completed — chunkSeq={}, size={}, firstPk={}, \
                lastPk={}, checksum={}, intervalMs={}, cumulativeRows={}""",
                chunkSeq, chunk.size(), firstPk, lastPk, checksum, intervalMs, cumulativeRows);

        lastChunkAtMillis = now;
    }

    private static List<String> resolveSourceKeyFields(MigrationTemplate template) {
        return template.getPrimaryKeyColumns().stream()
                .map(c -> c.getSourceField() != null ? c.getSourceField() : c.getTargetField())
                .toList();
    }

    private String composePrimaryKey(Map<String, String> row) {
        if (row == null || primaryKeyFields.isEmpty()) return null;
        var sb = new StringBuilder();
        for (int i = 0; i < primaryKeyFields.size(); i++) {
            if (i > 0) sb.append(PK_SEPARATOR);
            var v = row.get(primaryKeyFields.get(i));
            sb.append(v == null ? "" : v);
        }
        return sb.toString();
    }

    private List<String> computeEvenlySpacedPkSamples(List<Map<String, String>> chunk) {
        if (primaryKeyFields.isEmpty()) return List.of();
        int size = chunk.size();
        int n = Math.min(sampleCount, size);
        if (n == 1) return List.of(composePrimaryKey(chunk.get(0)));
        var out = new ArrayList<String>(n);
        for (int i = 0; i < n; i++) {
            int idx = (int) Math.round((double) i * (size - 1) / (n - 1));
            out.add(composePrimaryKey(chunk.get(idx)));
        }
        return out;
    }

    private String computeChunkChecksum(List<Map<String, String>> chunk) {
        if (primaryKeyFields.isEmpty()) return null;
        try {
            var md = MessageDigest.getInstance("SHA-256");
            for (var row : chunk) {
                var pk = composePrimaryKey(row);
                md.update((pk == null ? "" : pk).getBytes(StandardCharsets.UTF_8));
                md.update((byte) '\n');
            }
            return toHexString(md.digest()).substring(0, CHECKSUM_PREFIX_LENGTH);
        } catch (NoSuchAlgorithmException e) {
            log.error("[computeChunkChecksum] SHA-256 algorithm unavailable — jobId={}", jobId, e);
            return null;
        }
    }

    private static String toHexString(byte[] bytes) {
        var sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
