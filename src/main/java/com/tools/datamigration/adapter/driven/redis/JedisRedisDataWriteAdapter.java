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
import lombok.extern.slf4j.Slf4j;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.Pipeline;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Redis write adapter using Jedis synchronous pipeline — suited for smaller datasets. */
@Slf4j
public class JedisRedisDataWriteAdapter implements DataWritePort {

    private static final JedisPoolConfig POOL_CONFIG = buildPoolConfig();

    private final ObjectMapper mapper;

    public JedisRedisDataWriteAdapter(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    private static JedisPoolConfig buildPoolConfig() {
        JedisPoolConfig cfg = new JedisPoolConfig();
        cfg.setMaxTotal(4);
        cfg.setMaxIdle(2);
        return cfg;
    }

    @Override
    public String targetName() {
        return Constants.REDIS_ADAPTER_NAME_JEDIS;
    }

    @Override
    public MigrationResult write(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {

        RedisConfig cfg = template.getRedis();
        int batchSize = template.getBatchSize();
        Instant start = Instant.now();
        long totalRead = 0;
        long keysWritten = 0;

        log.info(Constants.REDIS_WRITE_STARTING, cfg.getKeyPattern(),
                cfg.getClientType(), batchSize);

        try (JedisPool pool = buildPool(cfg, POOL_CONFIG);
             Jedis jedis = pool.getResource()) {

            List<Map<String, String>> chunk;

            while (!(chunk = source.nextChunk()).isEmpty()) {
                totalRead += chunk.size();

                try (Pipeline pipeline = jedis.pipelined()) {
                    for (Map<String, String> row : chunk) {
                        String key = resolveKey(cfg.getKeyPattern(), row);
                        String value = toJson(row);

                        if (cfg.getTtlSeconds() > 0) {
                            pipeline.setex(key, cfg.getTtlSeconds(), value);
                        } else {
                            pipeline.set(key, value);
                        }
                        keysWritten++;
                    }
                    pipeline.sync();
                }

                if (totalRead % Constants.PROGRESS_LOG_INTERVAL == 0) {
                    log.info(Constants.REDIS_PROGRESS, keysWritten);
                }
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

    private static JedisPool buildPool(RedisConfig cfg, JedisPoolConfig poolConfig) {
        if (cfg.getPassword() != null && !cfg.getPassword().isBlank()) {
            return new JedisPool(poolConfig, cfg.getHost(), cfg.getPort(),
                    2000, cfg.getPassword(), cfg.getDatabase());
        }
        return new JedisPool(poolConfig, cfg.getHost(), cfg.getPort(),
                2000, null, cfg.getDatabase());
    }
}
