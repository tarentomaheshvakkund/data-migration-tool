package com.tools.datamigration.adapter.driven.routing;

import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.TargetType;
import com.tools.datamigration.core.port.driven.DataSourcePort;
import com.tools.datamigration.core.port.driven.DataWritePort;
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
class RoutingDataWriteAdapterTest {

    @Mock private DataWritePort databaseAdapter;
    @Mock private DataWritePort kafkaAdapter;
    @Mock private DataWritePort cassandraAdapter;
    @Mock private DataWritePort redisAdapter;
    @Mock private DataSourcePort source;

    private RoutingDataWriteAdapter routing;
    private MigrationTemplate template;

    @BeforeEach
    void setUp() {
        routing = new RoutingDataWriteAdapter(databaseAdapter, kafkaAdapter, cassandraAdapter, redisAdapter);
        template = new MigrationTemplate();
    }

    @Test
    void shouldRouteToDatabaseByDefault() throws Exception {
        template.setTargetType(TargetType.DATABASE);
        MigrationResult expected = MigrationResult.of("t", "INSERT", 0, 0, 0, 0, 0);
        when(databaseAdapter.write(template, source)).thenReturn(expected);

        MigrationResult actual = routing.write(template, source);

        assertThat(actual).isSameAs(expected);
        verify(databaseAdapter).write(template, source);
        verifyNoInteractions(kafkaAdapter, cassandraAdapter, redisAdapter);
    }

    @Test
    void shouldRouteToKafka() throws Exception {
        template.setTargetType(TargetType.KAFKA);
        MigrationResult expected = MigrationResult.of("t", "KAFKA_PRODUCE", 0, 0, 0, 0, 0);
        when(kafkaAdapter.write(template, source)).thenReturn(expected);

        MigrationResult actual = routing.write(template, source);

        assertThat(actual).isSameAs(expected);
        verify(kafkaAdapter).write(template, source);
        verifyNoInteractions(databaseAdapter, cassandraAdapter, redisAdapter);
    }

    @Test
    void shouldRouteToCassandra() throws Exception {
        template.setTargetType(TargetType.CASSANDRA);
        MigrationResult expected = MigrationResult.of("t", "UPSERT", 0, 0, 0, 0, 0);
        when(cassandraAdapter.write(template, source)).thenReturn(expected);

        MigrationResult actual = routing.write(template, source);

        assertThat(actual).isSameAs(expected);
        verify(cassandraAdapter).write(template, source);
        verifyNoInteractions(databaseAdapter, kafkaAdapter, redisAdapter);
    }

    @Test
    void shouldRouteToRedis() throws Exception {
        template.setTargetType(TargetType.REDIS);
        MigrationResult expected = MigrationResult.of("t", "REDIS_WRITE", 0, 0, 0, 0, 0);
        when(redisAdapter.write(template, source)).thenReturn(expected);

        MigrationResult actual = routing.write(template, source);

        assertThat(actual).isSameAs(expected);
        verify(redisAdapter).write(template, source);
        verifyNoInteractions(databaseAdapter, kafkaAdapter, cassandraAdapter);
    }

    @Test
    void shouldComposeTargetName() {
        when(databaseAdapter.targetName()).thenReturn("DB");
        when(kafkaAdapter.targetName()).thenReturn("KFK");
        when(cassandraAdapter.targetName()).thenReturn("CAS");
        when(redisAdapter.targetName()).thenReturn("RED");

        assertThat(routing.targetName()).isEqualTo("Routing (DB | KFK | CAS | RED)");
    }

    @Test
    void shouldPropagateMigrationException() throws Exception {
        template.setTargetType(TargetType.DATABASE);
        MigrationException cause = new MigrationException("delegate failed");
        when(databaseAdapter.write(template, source)).thenThrow(cause);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> routing.write(template, source))
                .isSameAs(cause);
    }
}
