package com.tools.datamigration.agri.core.usecase;

import com.tools.datamigration.agri.core.port.driven.RagContextPort;
import com.tools.datamigration.agri.core.port.driving.FarmAssistantPort;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.stereotype.Service;

/**
 * Conversational farm assistant backed by Gemini with in-memory chat history.
 *
 * <p>How it works:
 * <ol>
 *   <li>Each request carries a {@code sessionId} — this is the conversation identifier.</li>
 *   <li>{@link MessageChatMemoryAdvisor} automatically loads prior messages for this session
 *       from {@link ChatMemory} and appends them to the prompt before calling Gemini.</li>
 *   <li>After Gemini replies, the advisor saves both the user message and Gemini's reply
 *       back into {@link ChatMemory} under the same session key.</li>
 *   <li>Next call with the same {@code sessionId}: Gemini sees the full conversation history.</li>
 * </ol>
 *
 * <p>The memory is in-process (JVM heap). Restarting the server clears all sessions.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FarmAssistantService implements FarmAssistantPort {

    private final ChatClient chatClient;
    private final ChatMemory chatMemory;
    private final AgriProperties agriProperties;
    private final RagContextPort ragContextPort;

    /**
     * Sends the farmer's message to Gemini, with full conversation history for this session.
     *
     * <p>Key Spring AI concept: {@link MessageChatMemoryAdvisor} is an "advisor" — middleware
     * that wraps every ChatClient call. Before the call it injects history; after the call it
     * saves the new exchange. The {@code sessionId} routes which conversation history to use.
     */
    @Override
    public String chat(String sessionId, String message) {
        log.info("action=farm-chat sessionId={} messageLength={}", sessionId, message.length());
        long t0 = System.nanoTime();
        String ragContext = ragContextPort.retrieveContext(message);
        String systemPrompt = agriProperties.getGemini().getPrompt().getChatSystemPrompt()
                + (ragContext != null ? ragContext : "");
        String raw = chatClient.prompt()
                .system(systemPrompt)
                .user(message)
                .advisors(MessageChatMemoryAdvisor.builder(chatMemory).conversationId(sessionId).build())
                .call()
                .content();
        String reply = (raw != null) ? raw : "";
        log.info("action=farm-chat sessionId={} elapsedMs={}",
                sessionId, (System.nanoTime() - t0) / 1_000_000L);
        return reply;
    }
}
