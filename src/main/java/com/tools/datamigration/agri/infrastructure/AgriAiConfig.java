package com.tools.datamigration.agri.infrastructure;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the Spring AI {@link ChatClient} used by all agri adapters.
 * Backed by Vertex AI Gemini; authenticated via Application Default Credentials (ADC).
 * Run: gcloud auth application-default login
 */
@Configuration
@EnableConfigurationProperties(AgriProperties.class)
public class AgriAiConfig {

    @Bean
    public ChatClient chatClient(ChatModel chatModel) {
        return ChatClient.create(chatModel);
    }

    /**
     * Shared in-memory store for all chat conversations.
     * Each session is keyed by its {@code sessionId}.
     * Scoped to the JVM — cleared on restart.
     */
    @Bean
    public ChatMemory chatMemory() {
        return MessageWindowChatMemory.builder()
                .maxMessages(20)
                .build();
    }
}
