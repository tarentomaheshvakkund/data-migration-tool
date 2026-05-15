package com.tools.datamigration.agri.core.usecase;

import com.tools.datamigration.agri.core.domain.CropRecommendation;
import com.tools.datamigration.agri.core.domain.DiseaseDetectionResult;
import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.core.port.driven.CropRecommendationPort;
import com.tools.datamigration.agri.core.port.driven.DiseaseDetectionPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Core use case for agricultural AI advisory.
 * Orchestrates: Vertex AI crop prediction → Gemini advice generation.
 * No business logic lives in the adapters.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgriAdvisoryService {

    private final CropRecommendationPort cropRecommendationPort;
    private final DiseaseDetectionPort   diseaseDetectionPort;

    /**
     * Given soil data, calls Vertex AI for crop prediction,
     * then Gemini for farmer-friendly advice.
     *
     * @param soilProfile farmer's soil readings
     * @return full recommendation with crop + advice
     */
    public CropRecommendation recommendCrop(SoilProfile soilProfile) {
        long t0 = System.nanoTime();
        log.info("action=recommend-crop status=start ph={} nitrogen={} rainfall={}",
                soilProfile.ph(), soilProfile.nitrogen(), soilProfile.rainfall());
        CropRecommendation result = cropRecommendationPort.recommend(soilProfile);
        log.info("action=recommend-crop status=ok crop={} confidence={} totalElapsedMs={}",
                result.recommendedCrop(), String.format("%.3f", result.confidence()),
                (System.nanoTime() - t0) / 1_000_000L);
        return result;
    }

    /**
     * Given a leaf image, calls Vertex AI Vision for disease detection,
     * then Gemini for treatment advice.
     *
     * @param imageBytes raw bytes of uploaded leaf photo
     * @return detection result with disease name + treatment
     */
    public DiseaseDetectionResult detectDisease(byte[] imageBytes) {
        long t0 = System.nanoTime();
        log.info("action=detect-disease status=start imageSizeKb={}", imageBytes.length / 1024);
        DiseaseDetectionResult result = diseaseDetectionPort.detect(imageBytes);
        log.info("action=detect-disease status=ok disease={} confidence={} totalElapsedMs={}",
                result.diseaseName(), String.format("%.3f", result.confidence()),
                (System.nanoTime() - t0) / 1_000_000L);
        return result;
    }
}
