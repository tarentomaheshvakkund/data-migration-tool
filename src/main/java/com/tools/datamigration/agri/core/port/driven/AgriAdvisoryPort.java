package com.tools.datamigration.agri.core.port.driven;

import com.tools.datamigration.agri.core.domain.SoilProfile;

/**
 * Outbound port — Gemini LLM advisory text generation.
 * Implemented by {@code GeminiAgriAdvisoryAdapter}.
 */
public interface AgriAdvisoryPort {

    /**
     * Generates farmer-friendly advisory text using Gemini.
     *
     * @param soilProfile       the farmer's soil data
     * @param recommendedCrop   crop predicted by the ML model
     * @return human-readable farming advice (2–4 sentences)
     */
    String generateAdvice(SoilProfile soilProfile, String recommendedCrop);

    /**
     * Generates treatment advice for a detected disease using Gemini.
     *
     * @param diseaseName  the detected disease name
     * @return treatment and prevention steps
     */
    String generateTreatment(String diseaseName);
}
