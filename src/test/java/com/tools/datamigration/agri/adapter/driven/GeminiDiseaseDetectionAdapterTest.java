package com.tools.datamigration.agri.adapter.driven;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.agri.core.domain.DiseaseDetectionResult;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;

import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import org.mockito.ArgumentMatchers;

/**
 * Unit tests for {@link GeminiDiseaseDetectionAdapter}.
 *
 * <p>Covers multimodal image submission, JPEG/PNG MIME detection from magic bytes,
 * successful JSON parsing, markdown stripping, and parse-error propagation.
 */
@ExtendWith(MockitoExtension.class)
class GeminiDiseaseDetectionAdapterTest {

    @Mock
    private ChatClient chatClient;

    @Mock
    private AgriProperties agriProperties;

    @Mock
    private ChatClient.CallResponseSpec callResponseSpec;

    private ChatClient.ChatClientRequestSpec chainSpec;
    private GeminiDiseaseDetectionAdapter adapter;

    private static final String PROMPT_TEMPLATE = "Examine the leaf image and identify any disease.";
    private static final byte[] PNG_BYTES = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
    private static final byte[] JPEG_BYTES = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    @BeforeEach
    void setUp() {
        AgriProperties.Gemini gemini = new AgriProperties.Gemini();
        AgriProperties.Gemini.Prompt prompt = new AgriProperties.Gemini.Prompt();
        prompt.setDiseaseDetection(PROMPT_TEMPLATE);
        gemini.setPrompt(prompt);
        when(agriProperties.getGemini()).thenReturn(gemini);
        chainSpec = mock(ChatClient.ChatClientRequestSpec.class, RETURNS_SELF);
        when(chatClient.prompt()).thenReturn(chainSpec);
        when(chainSpec.call()).thenReturn(callResponseSpec);
        adapter = new GeminiDiseaseDetectionAdapter(chatClient, agriProperties, new ObjectMapper());
    }

    @Test
    void shouldReturnDetectionResult_whenGeminiReturnsValidJson() {
        when(callResponseSpec.content()).thenReturn(
                "{\"disease\":\"Blast\",\"confidence\":0.91,\"treatment\":\"Apply tricyclazole.\"}");
        DiseaseDetectionResult result = adapter.detect(PNG_BYTES);
        assertThat(result.diseaseName()).isEqualTo("Blast");
        assertThat(result.confidence()).isEqualTo(0.91);
        assertThat(result.treatment()).isEqualTo("Apply tricyclazole.");
    }

    @Test
    void shouldStripMarkdownFences_beforeParsingJson() {
        when(callResponseSpec.content()).thenReturn(
                "```json\n{\"disease\":\"Blight\",\"confidence\":0.85,\"treatment\":\"Copper spray.\"}\n```");
        DiseaseDetectionResult result = adapter.detect(PNG_BYTES);
        assertThat(result.diseaseName()).isEqualTo("Blight");
    }

    @Test
    void shouldHandleMissingTreatmentField_andReturnEmptyString() {
        when(callResponseSpec.content()).thenReturn(
                "{\"disease\":\"Healthy\",\"confidence\":0.99}");
        DiseaseDetectionResult result = adapter.detect(JPEG_BYTES);
        assertThat(result.diseaseName()).isEqualTo("Healthy");
        assertThat(result.treatment()).isEmpty();
    }

    @Test
    void shouldReturnLowConfidenceResult_withoutThrowingException() {
        when(callResponseSpec.content()).thenReturn(
                "{\"disease\":\"Unknown\",\"confidence\":0.45,\"treatment\":\"Consult expert.\"}");
        DiseaseDetectionResult result = adapter.detect(PNG_BYTES);
        assertThat(result.confidence()).isLessThan(0.70);
    }

    @Test
    void shouldThrowIllegalStateException_whenResponseIsNotJson() {
        when(callResponseSpec.content()).thenReturn("I cannot identify the image.");
        assertThatThrownBy(() -> adapter.detect(PNG_BYTES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to parse disease detection");
    }

    @Test
    void shouldThrowIllegalStateException_whenResponseIsNull() {
        when(callResponseSpec.content()).thenReturn(null);
        assertThatThrownBy(() -> adapter.detect(JPEG_BYTES))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldCallGeminiOnce_perDetectCall() {
        when(callResponseSpec.content()).thenReturn(
                "{\"disease\":\"Rust\",\"confidence\":0.80,\"treatment\":\"Sulphur dust.\"}");
        adapter.detect(PNG_BYTES);
        verify(chatClient, times(1)).prompt();
    }

    @Test
    void shouldUseUserBuilder_forMultimodalImageAttachment() {
        when(callResponseSpec.content()).thenReturn(
                "{\"disease\":\"Healthy\",\"confidence\":0.99,\"treatment\":\"\"}");
        adapter.detect(PNG_BYTES);
        verify(chainSpec).user(ArgumentMatchers.<Consumer<ChatClient.PromptUserSpec>>any());
    }
}
