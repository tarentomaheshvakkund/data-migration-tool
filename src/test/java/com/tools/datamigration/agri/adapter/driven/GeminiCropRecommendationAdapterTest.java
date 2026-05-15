package com.tools.datamigration.agri.adapter.driven;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.agri.core.domain.CropRecommendation;
import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link GeminiCropRecommendationAdapter}.
 *
 * <p>Validates JSON parsing, markdown stripping, low-confidence logging path,
 * and graceful propagation of parse errors as {@link IllegalStateException}.
 */
@ExtendWith(MockitoExtension.class)
class GeminiCropRecommendationAdapterTest {

    @Mock
    private ChatClient chatClient;

    @Mock
    private AgriProperties agriProperties;

    @Mock
    private ChatClient.CallResponseSpec callResponseSpec;

    private ChatClient.ChatClientRequestSpec chainSpec;
    private GeminiCropRecommendationAdapter adapter;

    private static final SoilProfile SOIL = new SoilProfile(90, 42, 43, 20.8, 82.0, 6.5, 202.9);
    private static final String PROMPT_TEMPLATE =
            "N={0},P={1},K={2},T={3},H={4},pH={5},R={6}. Recommend crop.";

    @BeforeEach
    void setUp() {
        AgriProperties.Gemini gemini = new AgriProperties.Gemini();
        AgriProperties.Gemini.Prompt prompt = new AgriProperties.Gemini.Prompt();
        prompt.setCropRecommendation(PROMPT_TEMPLATE);
        gemini.setPrompt(prompt);
        when(agriProperties.getGemini()).thenReturn(gemini);
        chainSpec = mock(ChatClient.ChatClientRequestSpec.class, RETURNS_SELF);
        when(chatClient.prompt()).thenReturn(chainSpec);
        when(chainSpec.call()).thenReturn(callResponseSpec);
        adapter = new GeminiCropRecommendationAdapter(chatClient, agriProperties, new ObjectMapper());
    }

    @Test
    void shouldReturnRecommendation_whenGeminiReturnsValidJson() {
        when(callResponseSpec.content()).thenReturn(
                "{\"crop\":\"rice\",\"confidence\":0.92,\"advice\":\"Ensure proper irrigation.\"}");
        CropRecommendation result = adapter.recommend(SOIL);
        assertThat(result.recommendedCrop()).isEqualTo("rice");
        assertThat(result.confidence()).isEqualTo(0.92);
        assertThat(result.geminiAdvice()).isEqualTo("Ensure proper irrigation.");
    }

    @Test
    void shouldStripMarkdownFences_beforeParsingJson() {
        when(callResponseSpec.content()).thenReturn(
                "```json\n{\"crop\":\"wheat\",\"confidence\":0.88,\"advice\":\"Apply urea.\"}\n```");
        CropRecommendation result = adapter.recommend(SOIL);
        assertThat(result.recommendedCrop()).isEqualTo("wheat");
        assertThat(result.confidence()).isEqualTo(0.88);
    }

    @Test
    void shouldHandleMissingAdviceField_andReturnEmptyString() {
        when(callResponseSpec.content()).thenReturn(
                "{\"crop\":\"maize\",\"confidence\":0.80}");
        CropRecommendation result = adapter.recommend(SOIL);
        assertThat(result.recommendedCrop()).isEqualTo("maize");
        assertThat(result.geminiAdvice()).isEmpty();
    }

    @Test
    void shouldThrowIllegalStateException_whenGeminiResponseIsNotJson() {
        when(callResponseSpec.content()).thenReturn("Sorry, I cannot help with that.");
        assertThatThrownBy(() -> adapter.recommend(SOIL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to parse crop recommendation");
    }

    @Test
    void shouldThrowIllegalStateException_whenResponseIsNull() {
        when(callResponseSpec.content()).thenReturn(null);
        assertThatThrownBy(() -> adapter.recommend(SOIL))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldIncludeSoilValuesInPrompt() {
        when(callResponseSpec.content()).thenReturn(
                "{\"crop\":\"rice\",\"confidence\":0.9,\"advice\":\"ok\"}");
        adapter.recommend(SOIL);
        verify(chainSpec).user(contains("90.0"));
        verify(chainSpec).user(contains("6.5"));
    }

    @Test
    void shouldReturnLowConfidenceResult_withoutThrowingException() {
        when(callResponseSpec.content()).thenReturn(
                "{\"crop\":\"barley\",\"confidence\":0.50,\"advice\":\"Uncertain conditions.\"}");
        CropRecommendation result = adapter.recommend(SOIL);
        assertThat(result.confidence()).isLessThan(0.70);
        assertThat(result.recommendedCrop()).isEqualTo("barley");
    }
}
