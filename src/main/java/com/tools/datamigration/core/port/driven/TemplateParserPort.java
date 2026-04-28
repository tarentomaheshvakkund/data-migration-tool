package com.tools.datamigration.core.port.driven;

import com.tools.datamigration.core.domain.MigrationTemplate;

import java.io.InputStream;

/**
 * Outbound port for parsing a migration template from an input stream.
 *
 * <p>Decouples the serialization format (YAML, JSON, protobuf, database record)
 * from the application core. The current implementation parses YAML via Jackson.
 *
 * <p>Implementations should throw {@link IllegalArgumentException} on parse failure
 * so the global exception handler maps it to a 400 Bad Request.
 */
public interface TemplateParserPort {

    /**
     * Parses a {@link MigrationTemplate} from the given input stream.
     *
     * @param input raw bytes of the template definition
     * @return parsed (but not yet validated) {@link MigrationTemplate}
     * @throws IllegalArgumentException if the input cannot be parsed
     */
    MigrationTemplate parse(InputStream input);
}
