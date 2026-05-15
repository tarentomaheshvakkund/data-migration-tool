package com.tools.datamigration.agri.core.port.driven;

import com.tools.datamigration.agri.core.domain.FertiliserPlan;
import com.tools.datamigration.agri.core.domain.SoilProfile;

/**
 * Outbound port — Gemini fertiliser amendment advisor.
 * Implemented by {@code GeminiFertiliserAdvisorAdapter}.
 */
public interface FertiliserAdvisorPort {

    /**
     * Produces a fertiliser amendment plan for the given soil profile and chosen crop.
     *
     * @param soilProfile the farmer's current soil readings
     * @param crop        the crop the farmer intends to grow
     * @return a structured fertiliser plan
     */
    FertiliserPlan advise(SoilProfile soilProfile, String crop);
}
