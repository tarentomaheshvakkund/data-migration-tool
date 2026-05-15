package com.tools.datamigration.agri.adapter.driving.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.agri.core.port.driving.FarmAssistantPort;
import com.tools.datamigration.infrastructure.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Unit-level controller tests for {@link FarmChatController}.
 *
 * <p>Uses standalone MockMvc — no Spring context, no external dependencies.
 * The {@link GlobalExceptionHandler} is wired in to verify error response structure.
 */
@ExtendWith(MockitoExtension.class)
class FarmChatControllerTest {

    private MockMvc mockMvc;

    @Mock
    private FarmAssistantPort farmAssistantPort;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        FarmChatController controller = new FarmChatController(farmAssistantPort);
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    void shouldReturn200WithReply_whenValidRequestIsSent() throws Exception {
        when(farmAssistantPort.chat("farmer-001", "What crop should I grow?"))
                .thenReturn("You should grow rice.");
        FarmChatRequest request = new FarmChatRequest("farmer-001", "What crop should I grow?");
        mockMvc.perform(post("/api/agri/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId", is("farmer-001")))
                .andExpect(jsonPath("$.reply", is("You should grow rice.")));
    }

    @Test
    void shouldEchoSessionId_inResponse() throws Exception {
        when(farmAssistantPort.chat(anyString(), anyString())).thenReturn("Some reply");
        FarmChatRequest request = new FarmChatRequest("unique-session-xyz", "Hello");
        mockMvc.perform(post("/api/agri/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId", is("unique-session-xyz")));
    }

    @ParameterizedTest(name = "sessionId=''{0}'' message=''{1}''")
    @CsvSource({
            "'',    'What crop?'",
            "'   ', 'What crop?'",
            "'farmer-001', ''",
            "'farmer-001', '   '"
    })
    void shouldReturn400_whenSessionIdOrMessageIsBlank(String sessionId, String message) throws Exception {
        FarmChatRequest request = new FarmChatRequest(sessionId.strip(), message.strip());
        mockMvc.perform(post("/api/agri/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
        verify(farmAssistantPort, never()).chat(anyString(), anyString());
    }

    @Test
    void shouldReturn400_whenRequestBodyIsMissing() throws Exception {
        mockMvc.perform(post("/api/agri/chat")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        verify(farmAssistantPort, never()).chat(anyString(), anyString());
    }

    @Test
    void shouldReturn400_whenMessageExceedsMaxLength() throws Exception {
        String longMessage = "A".repeat(2001);
        FarmChatRequest request = new FarmChatRequest("farmer-001", longMessage);
        mockMvc.perform(post("/api/agri/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
        verify(farmAssistantPort, never()).chat(anyString(), anyString());
    }

    @Test
    void shouldDelegateToPort_withExactSessionIdAndMessage() throws Exception {
        when(farmAssistantPort.chat("s1", "How much water?")).thenReturn("2 litres/week");
        FarmChatRequest request = new FarmChatRequest("s1", "How much water?");
        mockMvc.perform(post("/api/agri/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
        verify(farmAssistantPort).chat("s1", "How much water?");
    }
}
