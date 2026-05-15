package com.tools.datamigration.agri.adapter.driven;

import com.tools.datamigration.agri.core.domain.FertiliserPlan;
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
 * Unit tests for {@link GeminiFertiliserAdvisorAdapter}.
 *
 * <p>Key assertion: {@code call().entity(FertiliserPlan.class)} is used instead of
 * {@code call().content()} — Spring AI handles JSON schema generation and deserialisation.
 * No {@code ObjectMapper}, no manual JSON parsing, no markdown stripping.
 */
@ExtendWith(MockitoExtension.class)
class GeminiFertiliserAdvisorAdapterTest {

    @Mock
    private ChatClient chatClient;

    @Mock
    private AgriProperties agriProperties;

    @Mock
    private ChatClient.CallResponseSpec callResponseSpec;

    private ChatClient.ChatClientRequestSpec chainSpec;

    private GeminiFertiliserAdvisorAdapter adapter;

    private static final String PROMPT_TEMPLATE = "N={0}, P={1}, K={2}, pH={3}. Crop: {4}.";
    private static final SoilProfile SOIL = new SoilProfile(80, 40, 20, 25, 80, 6.5, 200);

    @BeforeEach
    void setUp() {
        AgriProperties.Gemini gemini = new AgriProperties.Gemini();
        AgriProperties.Gemini.Prompt prompt = new AgriProperties.Gemini.Prompt();
        prompt.setFertiliserPlan(PROMPT_TEMPLATE);
        gemini.setPrompt(prompt);
        when(agriProperties.getGemini()).thenReturn(gemini);
        chainSpec = mock(ChatClient.ChatClientRequestSpec.class, RETURNS_SELF);
        when(chatClient.prompt()).thenReturn(chainSpec);
        when(chainSpec.call()).thenReturn(callResponseSpec);
        adapter = new GeminiFertiliserAdvisorAdapter(chatClient, agriProperties);
    }

    @Test
    void shouldReturnFertiliserPlan_whenGeminiRespondsSuccessfully() {
        FertiliserPlan expected = new FertiliserPlan("Urea", "DAP", "120 kg/ha", "Pre-sowing", "Split in two doses");
        when(callResponseSpec.entity(FertiliserPlan.class)).thenReturn(expected);
        FertiliserPlan result = adapter.advise(SOIL, "rice");
        assertThat(result).isEqualTo(expected);
    }

    @Test
    void shouldReturnEmptyPlan_whenGeminiReturnsNull() {
        when(callResponseSpec.entity(FertiliserPlan.class)).thenReturn(null);
        FertiliserPlan result = adapter.advise(SOIL, "wheat");
        assertThat(result).isNotNull();
        assertThat(result.primaryNutrient()).isEmpty();
    }

    @Test
    void shouldPassCropNameInPrompt() {
        when(callResponseSpec.entity(FertiliserPlan.class)).thenReturn(new FertiliserPlan("", "", "", "", ""));
        adapter.advise(SOIL, "mustard");
        verify(chainSpec).user(contains("mustard"));
    }

    @Test
    void shouldUseEntityBinding_notManualContentParsing() {
        when(callResponseSpec.entity(FertiliserPlan.class)).thenReturn(new FertiliserPlan("", "", "", "", ""));
        adapter.advise(SOIL, "rice");
        verify(callResponseSpec).entity(FertiliserPlan.class);
        verify(callResponseSpec, never()).content();
    }
}
