package com.tools.datamigration.agri.adapter.driven;

import com.tools.datamigration.agri.infrastructure.AgriProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link VertexRagContextService}.
 *
 * <p>The actual Vertex AI REST call is not exercised here — only the configuration
 * guard, disabled-flag, and graceful-fallback branches are covered, since the live
 * call requires valid GCP credentials and a real corpus.
 */
@ExtendWith(MockitoExtension.class)
class VertexRagContextServiceTest {

    private AgriProperties agriProperties;
    private VertexRagContextService service;

    private static final String VALID_CORPUS =
            "projects/ai-experiments-494805/locations/europe-west1/ragCorpora/4611686018427387904";

    @BeforeEach
    void setUp() {
        agriProperties = new AgriProperties();
        service = new VertexRagContextService(agriProperties);
    }

    @Test
    void shouldReturnEmpty_whenRagDisabled() {
        agriProperties.getRag().setEnabled(false);
        agriProperties.getRag().setCorpusName(VALID_CORPUS);
        assertThat(service.retrieveContext("What crop should I grow?")).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void shouldReturnEmpty_whenCorpusNameIsBlankOrNull(String corpusName) {
        agriProperties.getRag().setEnabled(true);
        agriProperties.getRag().setCorpusName(corpusName);
        assertThat(service.retrieveContext("What crop should I grow?")).isEmpty();
    }

    @Test
    void shouldReturnEmpty_whenGcpCredentialsFail() {
        agriProperties.getRag().setEnabled(true);
        agriProperties.getRag().setCorpusName(VALID_CORPUS);
        String result = service.retrieveContext("soil pH is 6.5");
        assertThat(result).isEmpty();
    }

    @Test
    void shouldReturnEmptyString_notNull_onAnyFailure() {
        agriProperties.getRag().setEnabled(true);
        agriProperties.getRag().setCorpusName("projects/bad/locations/bad/ragCorpora/bad");
        String result = service.retrieveContext("any query");
        assertThat(result).isNotNull().isEmpty();
    }

    @Test
    void shouldReturnEmpty_whenEnabledFlagIsFalseEvenWithValidCorpus() {
        agriProperties.getRag().setEnabled(false);
        agriProperties.getRag().setCorpusName(VALID_CORPUS);
        agriProperties.getRag().setTopK(10);
        assertThat(service.retrieveContext("fertiliser advice")).isEmpty();
    }
}
