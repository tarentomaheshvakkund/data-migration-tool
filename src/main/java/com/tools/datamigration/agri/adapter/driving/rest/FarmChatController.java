package com.tools.datamigration.agri.adapter.driving.rest;

import com.tools.datamigration.agri.core.port.driving.FarmAssistantPort;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * REST entry-point for the conversational farm assistant.
 *
 * <p>Endpoint: {@code POST /api/agri/chat}
 *
 * <p>The caller maintains a {@code sessionId} across requests to continue a conversation.
 * A new or different {@code sessionId} starts a fresh conversation.
 *
 * <pre>
 * Turn 1:  POST /api/agri/chat  {"sessionId":"farmer-001","message":"My soil pH is 6.5, nitrogen 80. What crop?"}
 * Turn 2:  POST /api/agri/chat  {"sessionId":"farmer-001","message":"How much water does it need per week?"}
 * Turn 3:  POST /api/agri/chat  {"sessionId":"farmer-001","message":"What fertiliser should I apply?"}
 * </pre>
 */
@Validated
@RestController
@RequestMapping("/api/agri")
@RequiredArgsConstructor
public class FarmChatController {

    private final FarmAssistantPort farmAssistantPort;

    /**
     * Accepts a farmer's chat message and returns Gemini's reply.
     * The {@code sessionId} in the request body identifies the conversation;
     * repeated calls with the same {@code sessionId} continue the same session.
     *
     * @param request validated request body containing sessionId and message
     * @return 200 OK with the assistant's reply
     */
    @PostMapping("/chat")
    public ResponseEntity<FarmChatResponse> chat(@Valid @RequestBody FarmChatRequest request) {
        String reply = farmAssistantPort.chat(request.sessionId(), request.message());
        return ResponseEntity.ok(new FarmChatResponse(request.sessionId(), reply));
    }
}
