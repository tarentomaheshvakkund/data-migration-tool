package com.tools.datamigration.agri.core.port.driven;

import com.tools.datamigration.agri.core.domain.CropRecommendation;
import com.tools.datamigration.agri.core.domain.SoilProfile;

/**
 * Outbound port — crop recommendation ML model.
 * Implemented by {@code VertexAiCropRecommendationAdapter}.
 */
public interface CropRecommendationPort {

    /**
     * Calls the deployed Vertex AI AutoML Tables endpoint with soil data
     * and returns the predicted crop and confidence score.
     *
     * @param soilProfile input soil features
     * @return recommendation with crop name and confidence
     */
    CropRecommendation recommend(SoilProfile soilProfile);
}
