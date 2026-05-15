package com.tools.datamigration.agri.adapter.driving.rest;

import com.tools.datamigration.agri.core.domain.SoilProfile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * HTTP request body for the fertiliser amendment advisor.
 *
 * @param crop        the crop the farmer intends to grow
 * @param soilProfile current soil readings
 */
public record FertiliserRequest(
        @NotBlank(message = "crop must not be blank")
        @Size(max = 100, message = "crop must not exceed 100 characters")
        String crop,

        @NotNull(message = "soilProfile must not be null")
        @Valid
        SoilProfile soilProfile) {}
