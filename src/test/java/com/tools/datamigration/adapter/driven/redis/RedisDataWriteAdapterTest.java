package com.tools.datamigration.adapter.driven.redis;

import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.RedisClientType;
import com.tools.datamigration.core.domain.RedisConfig;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisDataWriteAdapterTest {

    @Mock private LettuceRedisDataWriteAdapter lettuce;
    @Mock private JedisRedisDataWriteAdapter jedis;
    @Mock private DataSourcePort source;

    private RedisDataWriteAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new RedisDataWriteAdapter(lettuce, jedis);
    }

    @Test
    void shouldReturnCompositeTargetName() {
        assertThat(adapter.targetName()).isEqualTo("Redis (Lettuce | Jedis)");
    }

    @Test
    void shouldRouteToJedisWhenClientTypeJedis() throws Exception {
        MigrationTemplate t = new MigrationTemplate();
        RedisConfig cfg = new RedisConfig();
        cfg.setClientType(RedisClientType.JEDIS);
        t.setRedis(cfg);
        MigrationResult expected = MigrationResult.of("t", "REDIS_WRITE", 0, 0, 0, 0, 0);
        when(jedis.write(t, source)).thenReturn(expected);

        MigrationResult actual = adapter.write(t, source);

        assertThat(actual).isSameAs(expected);
        verify(jedis).write(t, source);
        verifyNoInteractions(lettuce);
    }

    @Test
    void shouldRouteToLettuceWhenClientTypeLettuce() throws Exception {
        MigrationTemplate t = new MigrationTemplate();
        RedisConfig cfg = new RedisConfig();
        cfg.setClientType(RedisClientType.LETTUCE);
        t.setRedis(cfg);
        MigrationResult expected = MigrationResult.of("t", "REDIS_WRITE", 0, 0, 0, 0, 0);
        when(lettuce.write(t, source)).thenReturn(expected);

        MigrationResult actual = adapter.write(t, source);

        assertThat(actual).isSameAs(expected);
        verify(lettuce).write(t, source);
        verifyNoInteractions(jedis);
    }

    @Test
    void shouldDefaultToLettuceWhenRedisConfigMissing() throws Exception {
        MigrationTemplate t = new MigrationTemplate();
        MigrationResult expected = MigrationResult.of("t", "REDIS_WRITE", 0, 0, 0, 0, 0);
        when(lettuce.write(t, source)).thenReturn(expected);

        MigrationResult actual = adapter.write(t, source);

        assertThat(actual).isSameAs(expected);
        verify(lettuce).write(t, source);
        verifyNoInteractions(jedis);
    }
}
