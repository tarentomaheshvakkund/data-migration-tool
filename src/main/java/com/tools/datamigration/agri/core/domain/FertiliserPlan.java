package com.tools.datamigration.agri.core.domain;

/**
 * Fertiliser amendment plan produced by Gemini for a given soil profile and crop.
 *
 * @param primaryNutrient   main fertiliser to apply (e.g., "Urea — 46% N")
 * @param secondaryNutrient supporting fertiliser (e.g., "DAP — 18-46-0")
 * @param applicationRate   quantity and method (e.g., "120 kg/ha Urea, 60 kg/ha DAP")
 * @param timing            when to apply (e.g., "Basal at sowing; top-dress Urea at 30 days")
 * @param notes             additional cautions or tips for the farmer
 */
public record FertiliserPlan(
        String primaryNutrient,
        String secondaryNutrient,
        String applicationRate,
        String timing,
        String notes
) {}
