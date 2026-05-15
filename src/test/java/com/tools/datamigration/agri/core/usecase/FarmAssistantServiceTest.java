package com.tools.datamigration.agri.core.usecase;

import com.tools.datamigration.agri.core.port.driven.RagContextPort;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link FarmAssistantService}.
 *
 * <p>All Spring AI collaborators (ChatClient, ChatMemory) are mocked to keep tests
 * fast and free of external dependencies.
 *
 * <p>The ChatClient fluent chain is mocked using {@code RETURNS_SELF} on the
 * {@code ChatClientRequestSpec} so every builder method transparently returns
 * the same mock — only {@code call().content()} needs explicit stubbing.
 */
@ExtendWith(MockitoExtension.class)
class FarmAssistantServiceTest {

    @Mock
    private ChatClient chatClient;

    @Mock
    private ChatMemory chatMemory;

    @Mock
    private AgriProperties agriProperties;

    @Mock
    private RagContextPort ragContextPort;

    @Mock
    private ChatClient.CallResponseSpec callResponseSpec;

    /**
     * Single mock for the entire fluent ChatClient chain.
     * {@code RETURNS_SELF} makes every chained method (system, user, advisors) return this mock,
     * avoiding the need to stub each builder step individually.
     */
    private ChatClient.ChatClientRequestSpec chainSpec;

    private FarmAssistantService service;

    /**
     * Shared system prompt returned by the mocked AgriProperties.
     */
    private static final String SYSTEM_PROMPT = "You are an agricultural assistant.";

    @BeforeEach
    void setUp() {
        AgriProperties.Gemini gemini = new AgriProperties.Gemini();
        AgriProperties.Gemini.Prompt prompt = new AgriProperties.Gemini.Prompt();
        prompt.setChatSystemPrompt(SYSTEM_PROMPT);
        gemini.setPrompt(prompt);
        when(agriProperties.getGemini()).thenReturn(gemini);
        chainSpec = mock(ChatClient.ChatClientRequestSpec.class, RETURNS_SELF);
        when(chatClient.prompt()).thenReturn(chainSpec);
        when(chainSpec.call()).thenReturn(callResponseSpec);
        service = new FarmAssistantService(chatClient, chatMemory, agriProperties, ragContextPort);
    }

    @Test
    void shouldReturnGeminiReply_whenChatIsCalledWithValidInput() {
        when(callResponseSpec.content()).thenReturn("Grow rice in your conditions.");
        String reply = service.chat("session-1", "What crop should I grow?");
        assertThat(reply).isEqualTo("Grow rice in your conditions.");
    }

    @Test
    void shouldReturnEmptyString_whenGeminiContentIsNull() {
        when(callResponseSpec.content()).thenReturn(null);
        String reply = service.chat("session-1", "What crop?");
        assertThat(reply).isEmpty();
    }

    @Test
    void shouldUseSystemPromptFromProperties() {
        when(callResponseSpec.content()).thenReturn("Some reply");
        service.chat("session-1", "Hello");
        verify(chainSpec).system(SYSTEM_PROMPT);
    }

    @Test
    void shouldPassMessageToGemini() {
        when(callResponseSpec.content()).thenReturn("Some reply");
        String userMessage = "My soil pH is 6.5. What fertiliser?";
        service.chat("session-42", userMessage);
        verify(chainSpec).user(userMessage);
    }

    @Test
    void shouldCallGeminiTwice_whenTwoDifferentSessionsChat() {
        when(callResponseSpec.content()).thenReturn("Reply A", "Reply B");
        String replyA = service.chat("farmer-001", "Question A");
        String replyB = service.chat("farmer-002", "Question B");
        assertThat(replyA).isEqualTo("Reply A");
        assertThat(replyB).isEqualTo("Reply B");
        verify(chatClient, times(2)).prompt();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void shouldReturnNonNullString_whenGeminiReturnsNullOrEmpty(String content) {
        when(callResponseSpec.content()).thenReturn(content);
        String reply = service.chat("session-1", "Any question");
        assertThat(reply).isNotNull();
    }
}
