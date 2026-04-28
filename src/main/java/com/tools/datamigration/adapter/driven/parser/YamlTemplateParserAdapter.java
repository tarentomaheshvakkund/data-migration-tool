package com.tools.datamigration.adapter.driven.parser;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.port.driven.TemplateParserPort;
import com.tools.datamigration.core.util.Constants;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;

/**
 * Outbound adapter that implements {@link TemplateParserPort} by deserializing
 * a YAML document into a {@link MigrationTemplate} using Jackson.
 *
 * <p>{@code FAIL_ON_UNKNOWN_PROPERTIES} is disabled to allow forward-compatible
 * templates — extra keys in the YAML are silently ignored, so older templates
 * continue to work after new fields are added.
 *
 * <p>A future adapter could parse JSON, protobuf, or fetch the template from a
 * configuration store without touching the application core.
 */
@Component
public class YamlTemplateParserAdapter implements TemplateParserPort {

    private static final ObjectMapper YAML_MAPPER = new ObjectMapper(new YAMLFactory())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /**
     * Parses a YAML input stream into a {@link MigrationTemplate}.
     *
     * @param input raw YAML bytes
     * @return parsed (unvalidated) template
     * @throws IllegalArgumentException if the YAML is malformed or cannot be mapped
     */
    @Override
    public MigrationTemplate parse(InputStream input) {
        try {
            return YAML_MAPPER.readValue(input, MigrationTemplate.class);
        } catch (IOException ex) {
            throw new IllegalArgumentException(
                    Constants.YAML_PARSE_ERROR_PREFIX + ex.getMessage(), ex);
        }
    }
}
