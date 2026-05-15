package com.tools.datamigration.agri.core.port.driven;

import com.tools.datamigration.agri.core.domain.DiseaseDetectionResult;

/**
 * Outbound port — plant disease detection model.
 * Implemented by {@code VertexAiDiseaseDetectionAdapter}.
 */
public interface DiseaseDetectionPort {

    /**
     * Sends the leaf image bytes to the deployed Vertex AI Vision endpoint
     * and returns the detected disease and confidence score.
     *
     * @param imageBytes raw bytes of the uploaded leaf image
     * @return detection result with disease name and confidence
     */
    DiseaseDetectionResult detect(byte[] imageBytes);
}
