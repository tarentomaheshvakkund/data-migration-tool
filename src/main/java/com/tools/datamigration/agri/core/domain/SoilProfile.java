package com.tools.datamigration.agri.core.domain;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

/**
 * Represents a soil reading submitted by a farmer.
 * Values map directly to the Kaggle Crop Recommendation dataset columns.
 *
 * @param nitrogen    nitrogen content (kg/ha)
 * @param phosphorus  phosphorus content (kg/ha)
 * @param potassium   potassium content (kg/ha)
 * @param temperature ambient temperature (°C)
 * @param humidity    relative humidity (%)
 * @param ph          soil pH (0–14)
 * @param rainfall    rainfall (mm)
 */
public record SoilProfile(
        @DecimalMin("0.0") double nitrogen,
        @DecimalMin("0.0") double phosphorus,
        @DecimalMin("0.0") double potassium,
        @DecimalMin("-10.0") @DecimalMax("60.0") double temperature,
        @DecimalMin("0.0") @DecimalMax("100.0") double humidity,
        @DecimalMin("0.0") @DecimalMax("14.0") double ph,
        @DecimalMin("0.0") double rainfall
) {}
