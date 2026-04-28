package com.tools.datamigration.adapter.driven.redis;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.RedisConfig;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.DataWritePort;
import com.tools.datamigration.core.util.Constants;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.async.RedisAsyncCommands;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Redis write adapter using Lettuce async pipelining — best for bulk ingestion. */
@Slf4j
public class LettuceRedisDataWriteAdapter implements DataWritePort {

    private final ObjectMapper mapper;

    public LettuceRedisDataWriteAdapter(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String targetName() {
        return Constants.REDIS_ADAPTER_NAME_LETTUCE;
    }

    @Override
    public MigrationResult write(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {

        RedisConfig cfg = template.getRedis();
        Instant start = Instant.now();
        long totalRead = 0;
        long keysWritten = 0;

        log.info(Constants.REDIS_WRITE_STARTING, cfg.getKeyPattern(),
                cfg.getClientType(), template.getBatchSize());

        RedisURI uri = buildUri(cfg);
        try (RedisClient client = RedisClient.create(uri);
             StatefulRedisConnection<String, String> conn = client.connect()) {

            RedisAsyncCommands<String, String> async = conn.async();
            conn.setAutoFlushCommands(false);

            List<Map<String, String>> chunk;
            int pendingCommands = 0;

            while (!(chunk = source.nextChunk()).isEmpty()) {
                totalRead += chunk.size();
                for (Map<String, String> row : chunk) {
                    String key = resolveKey(cfg.getKeyPattern(), row);
                    String value = toJson(row);

                    if (cfg.getTtlSeconds() > 0) {
                        async.setex(key, cfg.getTtlSeconds(), value);
                    } else {
                        async.set(key, value);
                    }
                    pendingCommands++;
                    keysWritten++;

                    if (pendingCommands >= cfg.getPipelineFlushSize()) {
                        conn.flushCommands();
                        pendingCommands = 0;
                    }
                }

                if (totalRead % Constants.PROGRESS_LOG_INTERVAL == 0) {
                    log.info(Constants.REDIS_PROGRESS, keysWritten);
                }
            }

            if (pendingCommands > 0) {
                conn.flushCommands();
            }

        } catch (IOException e) {
            throw new MigrationException(
                    Constants.REDIS_MIGRATION_FAILED.formatted(cfg.getKeyPattern(), e.getMessage()), e);
        }

        long elapsedMs = Duration.between(start, Instant.now()).toMillis();
        log.info(Constants.REDIS_MIGRATION_COMPLETE, cfg.getKeyPattern(), keysWritten, elapsedMs);

        return MigrationResult.of(cfg.getKeyPattern(), "REDIS_SET",
                totalRead, keysWritten, 0L, 0L, elapsedMs);
    }

    private static String resolveKey(String pattern, Map<String, String> row) {
        String key = pattern;
        for (Map.Entry<String, String> entry : row.entrySet()) {
            String placeholder = "{" + entry.getKey() + "}";
            if (key.contains(placeholder)) {
                key = key.replace(placeholder, entry.getValue() != null ? entry.getValue() : "");
            }
        }
        return key;
    }

    private String toJson(Map<String, String> row) throws MigrationException {
        try {
            return mapper.writeValueAsString(row);
        } catch (JsonProcessingException e) {
            throw new MigrationException("Failed to serialize row to JSON: " + e.getMessage(), e);
        }
    }

    private static RedisURI buildUri(RedisConfig cfg) {
        RedisURI.Builder builder = RedisURI.builder()
                .withHost(cfg.getHost())
                .withPort(cfg.getPort())
                .withDatabase(cfg.getDatabase());
        if (cfg.getPassword() != null && !cfg.getPassword().isBlank()) {
            builder.withPassword(cfg.getPassword().toCharArray());
        }
        return builder.build();
    }
}
