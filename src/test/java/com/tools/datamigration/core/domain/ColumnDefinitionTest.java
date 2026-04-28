package com.tools.datamigration.core.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ColumnDefinitionTest {

    @Test
    void shouldReturnSourceFieldAsTargetWhenOnlySourceSet() {
        ColumnDefinition col = new ColumnDefinition();
        col.setSourceField("email");
        assertThat(col.getTargetField()).isEqualTo("email");
        assertThat(col.getSourceField()).isEqualTo("email");
    }

    @Test
    void shouldReturnTargetFieldAsSourceWhenOnlyTargetSet() {
        ColumnDefinition col = new ColumnDefinition();
        col.setTargetField("email");
        assertThat(col.getSourceField()).isEqualTo("email");
        assertThat(col.getTargetField()).isEqualTo("email");
    }

    @Test
    void shouldUseDistinctSourceAndTargetWhenBothSet() {
        ColumnDefinition col = new ColumnDefinition();
        col.setSourceField("usr_first_name");
        col.setTargetField("firstname");
        assertThat(col.getSourceField()).isEqualTo("usr_first_name");
        assertThat(col.getTargetField()).isEqualTo("firstname");
    }

    @Test
    void shouldFallBackWhenFieldIsBlank() {
        ColumnDefinition col = new ColumnDefinition();
        col.setSourceField("  ");
        col.setTargetField("name");
        assertThat(col.getSourceField()).isEqualTo("name");
    }

    @Test
    void shouldExposeBackwardCompatibleAliases() {
        ColumnDefinition col = new ColumnDefinition();
        col.setSourceField("src");
        col.setTargetField("tgt");
        assertThat(col.getName()).isEqualTo("tgt");
        assertThat(col.getCsvHeader()).isEqualTo("src");
    }

    @Test
    void shouldDefaultTypeToString() {
        assertThat(new ColumnDefinition().getType()).isEqualTo(ColumnType.STRING);
    }

    @Test
    void shouldDefaultPrimaryKeyToFalseAndNullableToTrue() {
        ColumnDefinition col = new ColumnDefinition();
        assertThat(col.isPrimaryKey()).isFalse();
        assertThat(col.isNullable()).isTrue();
    }
}
