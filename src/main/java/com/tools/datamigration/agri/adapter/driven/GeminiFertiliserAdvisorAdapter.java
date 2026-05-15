package com.tools.datamigration.agri.adapter.driven;

import com.tools.datamigration.agri.core.domain.FertiliserPlan;
import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.core.port.driven.FertiliserAdvisorPort;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

/**
 * Fertiliser amendment advisor backed by Gemini via Spring AI typed response binding.
 *
 * <p>Spring AI concept demonstrated: {@code call().entity(FertiliserPlan.class)}.
 * Unlike the crop/disease adapters that call {@code content()} and parse JSON manually,
 * this adapter lets Spring AI do the work:
 * <ol>
 *   <li>Generates a JSON schema from {@link FertiliserPlan} and appends it to the prompt.</li>
 *   <li>Calls Gemini.</li>
 *   <li>Deserialises the JSON response directly into a {@link FertiliserPlan} instance.</li>
 * </ol>
 * No {@code ObjectMapper}, no {@code stripMarkdown()}, no try-catch for JSON parsing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GeminiFertiliserAdvisorAdapter implements FertiliserAdvisorPort {

    private final ChatClient chatClient;
    private final AgriProperties agriProperties;

    @Override
    public FertiliserPlan advise(SoilProfile soilProfile, String crop) {
        log.info("action=gemini-fertiliser-advise status=start crop={}", crop);
        String prompt = buildPrompt(
                agriProperties.getGemini().getPrompt().getFertiliserPlan(),
                soilProfile.nitrogen(), soilProfile.phosphorus(), soilProfile.potassium(),
                soilProfile.ph(), crop);
        long t0 = System.nanoTime();
        FertiliserPlan plan = chatClient.prompt()
                .user(prompt)
                .call()
                .entity(FertiliserPlan.class);
        log.info("action=gemini-fertiliser-advise status=ok crop={} elapsedMs={}",
                crop, (System.nanoTime() - t0) / 1_000_000L);
        return plan != null ? plan : new FertiliserPlan("", "", "", "", "");
    }

    private static String buildPrompt(String template, Object... args) {
        String result = template;
        for (int i = 0; i < args.length; i++) {
            result = result.replace("{" + i + "}", String.valueOf(args[i]));
        }
        return result;
    }
}
