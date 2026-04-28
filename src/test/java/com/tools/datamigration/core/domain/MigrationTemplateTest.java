package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationTemplateTest {

    private static final String VALID_TABLE = "cb_users";

    private static ColumnDefinition pk(String name) {
        ColumnDefinition c = new ColumnDefinition();
        c.setTargetField(name);
        c.setPrimaryKey(true);
        return c;
    }

    private static ColumnDefinition col(String name) {
        ColumnDefinition c = new ColumnDefinition();
        c.setTargetField(name);
        return c;
    }

    private MigrationTemplate newInsertTemplate() {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName(VALID_TABLE);
        t.setColumns(List.of(col("a"), col("b")));
        return t;
    }

    @Test
    void shouldAcceptValidInsertTemplate() {
        assertThatCode(() -> newInsertTemplate().validate()).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectEmptyColumns() {
        MigrationTemplate t = newInsertTemplate();
        t.setColumns(List.of());
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("column");
    }

    @Test
    void shouldRejectNullColumns() {
        MigrationTemplate t = newInsertTemplate();
        t.setColumns(null);
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 500_001})
    void shouldRejectInvalidBatchSize(int batchSize) {
        MigrationTemplate t = newInsertTemplate();
        t.setBatchSize(batchSize);
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batchSize");
    }

    @Test
    void shouldRejectMissingTableName() {
        MigrationTemplate t = newInsertTemplate();
        t.setTableName(null);
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tableName");
    }

    @Test
    void shouldRejectUpsertWithoutPrimaryKey() {
        MigrationTemplate t = newInsertTemplate();
        t.setOperation(Operation.UPSERT);
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("primaryKey");
    }

    @Test
    void shouldAcceptUpsertWithPrimaryKey() {
        MigrationTemplate t = newInsertTemplate();
        t.setOperation(Operation.UPSERT);
        t.setColumns(List.of(pk("id"), col("name")));
        assertThatCode(t::validate).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectUnsafeTableName() {
        MigrationTemplate t = newInsertTemplate();
        t.setTableName("bad-table");
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldReturnUnmodifiableColumns() {
        MigrationTemplate t = newInsertTemplate();
        List<ColumnDefinition> cols = t.getColumns();
        ColumnDefinition extra = col("c");
        assertThatThrownBy(() -> cols.add(extra))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void shouldSeparatePrimaryAndNonPrimaryColumns() {
        MigrationTemplate t = newInsertTemplate();
        t.setColumns(List.of(pk("id"), col("name"), col("email")));
        assertThat(t.getPrimaryKeyColumns()).hasSize(1);
        assertThat(t.getNonPrimaryKeyColumns()).hasSize(2);
    }

    @Test
    void shouldRequireKafkaConfigWhenTargetIsKafka() {
        MigrationTemplate t = newInsertTemplate();
        t.setTargetType(TargetType.KAFKA);
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("kafka");
    }

    @Test
    void shouldRequireCassandraConfigWhenTargetIsCassandra() {
        MigrationTemplate t = newInsertTemplate();
        t.setTargetType(TargetType.CASSANDRA);
        t.setColumns(List.of(pk("id")));
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cassandra");
    }

    @Test
    void shouldRequireRedisConfigWhenTargetIsRedis() {
        MigrationTemplate t = newInsertTemplate();
        t.setTargetType(TargetType.REDIS);
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("redis");
    }

    @Test
    void shouldRequireKafkaSourceConfigWhenSourceIsKafka() {
        MigrationTemplate t = newInsertTemplate();
        t.setSourceType(SourceType.KAFKA);
        assertThatThrownBy(t::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("kafkaSource");
    }
}
