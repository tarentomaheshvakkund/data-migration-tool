package com.tools.datamigration.agri.adapter.driving.rest;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * HTTP request body for the conversational farm assistant.
 *
 * @param sessionId unique conversation identifier — same value across turns keeps conversation alive
 * @param message   the farmer's question or statement
 */
public record FarmChatRequest(
        @NotBlank(message = "sessionId must not be blank")
        @Size(max = 100, message = "sessionId must not exceed 100 characters")
        String sessionId,

        @NotBlank(message = "message must not be blank")
        @Size(max = 2000, message = "message must not exceed 2000 characters")
        String message) {}
