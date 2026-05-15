package com.tools.datamigration.agri.adapter.driving.rest;

import com.tools.datamigration.agri.core.domain.CropRecommendation;
import com.tools.datamigration.agri.core.domain.DiseaseDetectionResult;
import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.core.usecase.AgriAdvisoryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * REST entry-point for agricultural AI features.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>{@code POST /api/agri/recommend-crop}   — crop recommendation from soil data</li>
 *   <li>{@code POST /api/agri/detect-disease}    — plant disease from leaf image</li>
 * </ul>
 */
@Validated
@RestController
@RequestMapping("/api/agri")
@RequiredArgsConstructor
public class AgriAdvisoryController {

    private final AgriAdvisoryService agriAdvisoryService;

    /**
     * Returns a crop recommendation for the given soil profile.
     *
     * <p>Request body (JSON):
     * <pre>{@code
     * {
     *   "nitrogen": 90, "phosphorus": 42, "potassium": 43,
     *   "temperature": 20.8, "humidity": 82.0, "ph": 6.5, "rainfall": 202.9
     * }
     * }</pre>
     */
    @PostMapping("/recommend-crop")
    public ResponseEntity<CropRecommendation> recommendCrop(@Valid @RequestBody SoilProfile soilProfile) {
        return ResponseEntity.ok(agriAdvisoryService.recommendCrop(soilProfile));
    }

    /**
     * Accepts a leaf image upload and returns the detected disease + treatment.
     *
     * <p>Use {@code multipart/form-data} with field name {@code image}.
     */
    @PostMapping(value = "/detect-disease", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DiseaseDetectionResult> detectDisease(
            @RequestParam("image") MultipartFile image) throws IOException {

        byte[] imageBytes = image.getBytes();
        return ResponseEntity.ok(agriAdvisoryService.detectDisease(imageBytes));
    }
}
