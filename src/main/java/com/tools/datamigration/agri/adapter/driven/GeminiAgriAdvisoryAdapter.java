package com.tools.datamigration.agri.adapter.driven;

import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.core.port.driven.AgriAdvisoryPort;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Generates farmer-friendly agricultural advice using Gemini via Spring AI's {@link ChatClient}.
 * Prompt templates are externalised in {@code application.properties} under
 * {@code agri.gemini.prompt.*} so they can be tuned without recompilation.
 *
 * <p>Authentication: relies on Application Default Credentials (ADC).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GeminiAgriAdvisoryAdapter implements AgriAdvisoryPort {

    private final ChatClient chatClient;
    private final AgriProperties agriProperties;

    @Override
    public String generateAdvice(SoilProfile soilProfile, String recommendedCrop) {
        log.info("action=gemini-advice status=start crop={}", recommendedCrop);
        String prompt = buildPrompt(agriProperties.getGemini().getPrompt().getAdvice(),
                soilProfile.nitrogen(), soilProfile.phosphorus(), soilProfile.potassium(),
                soilProfile.temperature(), soilProfile.humidity(), soilProfile.ph(),
                soilProfile.rainfall(), recommendedCrop);
        long t0 = System.nanoTime();
        String advice = Objects.requireNonNullElse(chatClient.prompt().user(prompt).call().content(), "");
        log.info("action=gemini-advice status=ok crop={} responseChars={} elapsedMs={}",
                recommendedCrop, advice.length(), (System.nanoTime() - t0) / 1_000_000L);
        return advice;
    }

    @Override
    public String generateTreatment(String diseaseName) {
        log.info("action=gemini-treatment status=start disease={}", diseaseName);
        String prompt = buildPrompt(agriProperties.getGemini().getPrompt().getTreatment(), diseaseName);
        long t0 = System.nanoTime();
        String treatment = Objects.requireNonNullElse(chatClient.prompt().user(prompt).call().content(), "");
        log.info("action=gemini-treatment status=ok disease={} responseChars={} elapsedMs={}",
                diseaseName, treatment.length(), (System.nanoTime() - t0) / 1_000_000L);
        return treatment;
    }

    private static String buildPrompt(String template, Object... args) {
        String result = template;
        for (int i = 0; i < args.length; i++) {
            result = result.replace("{" + i + "}", String.valueOf(args[i]));
        }
        return result;
    }
}
