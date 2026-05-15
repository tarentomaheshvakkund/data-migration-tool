package com.tools.datamigration.agri.adapter.driven;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.agri.core.domain.DiseaseDetectionResult;
import com.tools.datamigration.agri.core.port.driven.DiseaseDetectionPort;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;

/**
 * Disease detection via Gemini Vision (multimodal).
 * Sends the leaf image directly to Gemini and parses its JSON response.
 *
 * <p>No custom model or endpoint needed — uses Google's Gemini model directly
 * (Gemini 2.0 Flash supports image input natively).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GeminiDiseaseDetectionAdapter implements DiseaseDetectionPort {

    private final ChatClient chatClient;
    private final AgriProperties agriProperties;
    private final ObjectMapper objectMapper;

    private static final double LOW_CONFIDENCE_THRESHOLD = 0.70;

    @Override
    public DiseaseDetectionResult detect(byte[] imageBytes) {
        log.info("action=gemini-disease-detect status=start imageSizeKb={}", imageBytes.length / 1024);

        String promptText = agriProperties.getGemini().getPrompt().getDiseaseDetection();
        MimeType mimeType = detectMimeType(imageBytes);

        long t0 = System.nanoTime();
        String raw = chatClient.prompt()
                .user(u -> u.text(promptText)
                        .media(mimeType, new ByteArrayResource(imageBytes)))
                .call()
                .content();
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

        return parseResponse(raw, elapsedMs);
    }

    private DiseaseDetectionResult parseResponse(String raw, long elapsedMs) {
        try {
            String json = stripMarkdown(raw);
            JsonNode node = objectMapper.readTree(json);
            String disease = node.get("disease").asText();
            double confidence = node.get("confidence").asDouble();
            String treatment = node.has("treatment") ? node.get("treatment").asText() : "";

            if (confidence < LOW_CONFIDENCE_THRESHOLD) {
                log.warn("action=gemini-disease-detect status=low-confidence disease={} confidence={} elapsedMs={}",
                        disease, String.format("%.3f", confidence), elapsedMs);
            } else {
                log.info("action=gemini-disease-detect status=ok disease={} confidence={} elapsedMs={}",
                        disease, String.format("%.3f", confidence), elapsedMs);
            }
            return new DiseaseDetectionResult(disease, confidence, treatment);
        } catch (Exception e) {
            log.error("action=gemini-disease-detect status=parse-error elapsedMs={} raw={}", elapsedMs, raw, e);
            throw new IllegalStateException("Failed to parse disease detection from Gemini response", e);
        }
    }

    /** Detects JPEG or PNG from magic bytes; defaults to PNG for other formats. */
    private static MimeType detectMimeType(byte[] bytes) {
        if (bytes.length >= 2 && bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xD8) {
            return MimeTypeUtils.IMAGE_JPEG;
        }
        return MimeTypeUtils.IMAGE_PNG;
    }

    private static String stripMarkdown(String text) {
        String trimmed = text.strip();
        if (trimmed.startsWith("```")) {
            int start = trimmed.indexOf('\n') + 1;
            int end = trimmed.lastIndexOf("```");
            return trimmed.substring(start, end).strip();
        }
        return trimmed;
    }
}
