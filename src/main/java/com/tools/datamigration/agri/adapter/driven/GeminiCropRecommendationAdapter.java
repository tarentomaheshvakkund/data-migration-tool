package com.tools.datamigration.agri.adapter.driven;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.agri.core.domain.CropRecommendation;
import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.core.port.driven.CropRecommendationPort;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

/**
 * Crop recommendation via Gemini text reasoning.
 * Sends soil readings as a structured prompt and parses Gemini's JSON response.
 *
 * <p>No custom model or endpoint needed — uses Google's Gemini model directly
 * via the project configured in {@code spring.ai.vertex.ai.gemini.*}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GeminiCropRecommendationAdapter implements CropRecommendationPort {

    private final ChatClient chatClient;
    private final AgriProperties agriProperties;
    private final ObjectMapper objectMapper;

    private static final double LOW_CONFIDENCE_THRESHOLD = 0.70;

    @Override
    public CropRecommendation recommend(SoilProfile soilProfile) {
        log.info("action=gemini-crop-recommend status=start ph={} nitrogen={} rainfall={}",
                soilProfile.ph(), soilProfile.nitrogen(), soilProfile.rainfall());

        String prompt = buildPrompt(
                agriProperties.getGemini().getPrompt().getCropRecommendation(),
                soilProfile.nitrogen(), soilProfile.phosphorus(), soilProfile.potassium(),
                soilProfile.temperature(), soilProfile.humidity(), soilProfile.ph(),
                soilProfile.rainfall());

        long t0 = System.nanoTime();
        String raw = chatClient.prompt()
                .user(prompt)
                .call()
                .content();
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

        return parseResponse(raw, elapsedMs);
    }

    private CropRecommendation parseResponse(String raw, long elapsedMs) {
        try {
            String json = stripMarkdown(raw);
            JsonNode node = objectMapper.readTree(json);
            String crop = node.get("crop").asText();
            double confidence = node.get("confidence").asDouble();
            String advice = node.has("advice") ? node.get("advice").asText() : "";

            if (confidence < LOW_CONFIDENCE_THRESHOLD) {
                log.warn("action=gemini-crop-recommend status=low-confidence crop={} confidence={} elapsedMs={}",
                        crop, String.format("%.3f", confidence), elapsedMs);
            } else {
                log.info("action=gemini-crop-recommend status=ok crop={} confidence={} elapsedMs={}",
                        crop, String.format("%.3f", confidence), elapsedMs);
            }
            return new CropRecommendation(crop, confidence, advice);
        } catch (Exception e) {
            log.error("action=gemini-crop-recommend status=parse-error elapsedMs={} raw={}", elapsedMs, raw, e);
            throw new IllegalStateException("Failed to parse crop recommendation from Gemini response", e);
        }
    }

    /** Replaces {0}, {1}, … tokens in the template without invoking MessageFormat, which fails on JSON braces. */
    private static String buildPrompt(String template, Object... args) {
        String result = template;
        for (int i = 0; i < args.length; i++) {
            result = result.replace("{" + i + "}", String.valueOf(args[i]));
        }
        return result;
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
