package com.tools.datamigration.agri.core.port.driving;

/**
 * Inbound port for the conversational farm assistant.
 *
 * <p>The {@code sessionId} identifies a unique conversation. Each call with the same
 * {@code sessionId} continues the same conversation — Gemini remembers prior messages.
 * A new {@code sessionId} starts a fresh conversation.
 */
public interface FarmAssistantPort {

    /**
     * Send a message to the farm assistant and get a reply.
     *
     * @param sessionId unique identifier for the conversation (e.g. "farmer-001")
     * @param message   the farmer's question or statement
     * @return Gemini's reply in plain text
     */
    String chat(String sessionId, String message);
}
