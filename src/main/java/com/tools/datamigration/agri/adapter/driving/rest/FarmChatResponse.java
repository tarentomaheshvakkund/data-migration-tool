package com.tools.datamigration.agri.adapter.driving.rest;

/**
 * HTTP response body from the conversational farm assistant.
 *
 * @param sessionId echoed back so the caller can correlate request/response
 * @param reply     Gemini's plain-text reply
 */
public record FarmChatResponse(String sessionId, String reply) {}
