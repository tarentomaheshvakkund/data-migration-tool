package com.tools.datamigration.agri.infrastructure;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed configuration for all agri-AI properties (prefix: {@code agri}).
 * Registered via {@code @EnableConfigurationProperties} in {@link AgriAiConfig}.
 *
 * <p>Maps to:
 * <pre>
 * agri:
 *   gemini:
 *     prompt:
 *       advice:               ...
 *       treatment:            ...
 *       crop-recommendation:  ...
 *       disease-detection:    ...
 * </pre>
 */
@Data
@ConfigurationProperties(prefix = "agri")
public class AgriProperties {

    private Gemini gemini = new Gemini();
    private Rag rag = new Rag();

    @Data
    public static class Gemini {
        private Prompt prompt = new Prompt();

        @Data
        public static class Prompt {
            private String advice;
            private String treatment;
            private String cropRecommendation;
            private String diseaseDetection;
            private String chatSystemPrompt;
            private String fertiliserPlan;
        }
    }

    @Data
    public static class Rag {
        /** Full resource name: projects/{project}/locations/{location}/ragCorpora/{id} */
        private String corpusName;
        private int topK = 5;
        private boolean enabled = true;
    }
}
