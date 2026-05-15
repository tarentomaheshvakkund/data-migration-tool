package com.tools.datamigration.agri.adapter.driven;

import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link GeminiAgriAdvisoryAdapter}.
 *
 * <p>Verifies that advice and treatment prompt templates are correctly interpolated
 * and that null Gemini responses are handled gracefully via {@code Objects.requireNonNullElse}.
 */
@ExtendWith(MockitoExtension.class)
class GeminiAgriAdvisoryAdapterTest {

    @Mock
    private ChatClient chatClient;

    @Mock
    private AgriProperties agriProperties;

    @Mock
    private ChatClient.CallResponseSpec callResponseSpec;

    private ChatClient.ChatClientRequestSpec chainSpec;
    private GeminiAgriAdvisoryAdapter adapter;

    private static final SoilProfile SOIL = new SoilProfile(90, 42, 43, 20.8, 82.0, 6.5, 202.9);
    private static final String ADVICE_TEMPLATE = "Soil N={0} P={1} K={2} T={3} H={4} pH={5} R={6}. Crop: {7}.";
    private static final String TREATMENT_TEMPLATE = "Disease: {0}. Provide treatment.";

    @BeforeEach
    void setUp() {
        AgriProperties.Gemini gemini = new AgriProperties.Gemini();
        AgriProperties.Gemini.Prompt prompt = new AgriProperties.Gemini.Prompt();
        prompt.setAdvice(ADVICE_TEMPLATE);
        prompt.setTreatment(TREATMENT_TEMPLATE);
        gemini.setPrompt(prompt);
        when(agriProperties.getGemini()).thenReturn(gemini);
        chainSpec = mock(ChatClient.ChatClientRequestSpec.class, RETURNS_SELF);
        when(chatClient.prompt()).thenReturn(chainSpec);
        when(chainSpec.call()).thenReturn(callResponseSpec);
        adapter = new GeminiAgriAdvisoryAdapter(chatClient, agriProperties);
    }

    @Test
    void shouldReturnAdvice_whenGeminiRespondsSuccessfully() {
        when(callResponseSpec.content()).thenReturn("Grow rice with adequate irrigation.");
        String result = adapter.generateAdvice(SOIL, "rice");
        assertThat(result).isEqualTo("Grow rice with adequate irrigation.");
    }

    @Test
    void shouldReturnEmptyString_whenGeminiAdviceIsNull() {
        when(callResponseSpec.content()).thenReturn(null);
        String result = adapter.generateAdvice(SOIL, "rice");
        assertThat(result).isNotNull().isEmpty();
    }

    @Test
    void shouldInterpolateCropNameInAdvicePrompt() {
        when(callResponseSpec.content()).thenReturn("advice");
        adapter.generateAdvice(SOIL, "maize");
        verify(chainSpec).user(contains("maize"));
    }

    @Test
    void shouldInterpolateSoilNitrogenInAdvicePrompt() {
        when(callResponseSpec.content()).thenReturn("advice");
        adapter.generateAdvice(SOIL, "wheat");
        verify(chainSpec).user(contains("90.0"));
    }

    @Test
    void shouldReturnTreatment_whenGeminiRespondsSuccessfully() {
        when(callResponseSpec.content()).thenReturn("Apply copper-based fungicide.");
        String result = adapter.generateTreatment("Blast");
        assertThat(result).isEqualTo("Apply copper-based fungicide.");
    }

    @Test
    void shouldReturnEmptyString_whenGeminiTreatmentIsNull() {
        when(callResponseSpec.content()).thenReturn(null);
        String result = adapter.generateTreatment("Blight");
        assertThat(result).isNotNull().isEmpty();
    }

    @Test
    void shouldInterpolateDiseaseNameInTreatmentPrompt() {
        when(callResponseSpec.content()).thenReturn("treatment");
        adapter.generateTreatment("Leaf Blight");
        verify(chainSpec).user(contains("Leaf Blight"));
    }

    @Test
    void shouldCallGeminiOncePerAdviceCall() {
        when(callResponseSpec.content()).thenReturn("advice");
        adapter.generateAdvice(SOIL, "rice");
        verify(chatClient, times(1)).prompt();
    }

    @Test
    void shouldCallGeminiOncePerTreatmentCall() {
        when(callResponseSpec.content()).thenReturn("treatment");
        adapter.generateTreatment("Rust");
        verify(chatClient, times(1)).prompt();
    }
}
