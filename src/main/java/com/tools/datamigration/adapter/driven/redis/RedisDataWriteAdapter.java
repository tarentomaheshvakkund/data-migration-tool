package com.tools.datamigration.adapter.driven.redis;

import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.RedisClientType;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.DataWritePort;
import lombok.extern.slf4j.Slf4j;

/**
 * Routes Redis writes to either the Lettuce or Jedis adapter based on
 * {@code redis.clientType} in the migration template.
 *
 * <ul>
 *   <li>{@link RedisClientType#LETTUCE} — async pipelining, best for millions of rows</li>
 *   <li>{@link RedisClientType#JEDIS} — synchronous pipeline.sync(), simpler</li>
 * </ul>
 */
@Slf4j
public class RedisDataWriteAdapter implements DataWritePort {

    private final LettuceRedisDataWriteAdapter lettuceAdapter;
    private final JedisRedisDataWriteAdapter jedisAdapter;

    public RedisDataWriteAdapter(LettuceRedisDataWriteAdapter lettuceAdapter,
                                 JedisRedisDataWriteAdapter jedisAdapter) {
        this.lettuceAdapter = lettuceAdapter;
        this.jedisAdapter = jedisAdapter;
    }

    @Override
    public String targetName() {
        return "Redis (Lettuce | Jedis)";
    }

    @Override
    public MigrationResult write(MigrationTemplate template, DataSourcePort source)
            throws MigrationException {
        RedisClientType clientType = template.getRedis() != null
                ? template.getRedis().getClientType()
                : RedisClientType.LETTUCE;

        log.debug("Routing Redis write to: {}", clientType);

        return switch (clientType) {
            case JEDIS -> jedisAdapter.write(template, source);
            default    -> lettuceAdapter.write(template, source);
        };
    }
}
