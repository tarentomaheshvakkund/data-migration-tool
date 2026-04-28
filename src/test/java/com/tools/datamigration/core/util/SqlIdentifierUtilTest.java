package com.tools.datamigration.core.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SqlIdentifierUtilTest {

    private static final String CONTEXT = "tableName";

    @ParameterizedTest
    @ValueSource(strings = {"users", "cb_users", "_internal", "UsersV2", "a", "A1", "col_123"})
    void shouldAcceptValidIdentifiers(String identifier) {
        assertThatCode(() -> SqlIdentifierUtil.validate(identifier, CONTEXT))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "\t"})
    void shouldRejectBlankIdentifiers(String identifier) {
        assertThatThrownBy(() -> SqlIdentifierUtil.validate(identifier, CONTEXT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(CONTEXT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1users", "users;DROP", "users--x", "table name", "user\"s", "a-b", "a.b"})
    void shouldRejectUnsafeIdentifiers(String identifier) {
        assertThatThrownBy(() -> SqlIdentifierUtil.validate(identifier, CONTEXT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(identifier);
    }

    @Test
    void shouldIncludeContextInErrorMessage() {
        String badId = "bad id";
        assertThatThrownBy(() -> SqlIdentifierUtil.validate(badId, "columnName"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("columnName");
    }
}
