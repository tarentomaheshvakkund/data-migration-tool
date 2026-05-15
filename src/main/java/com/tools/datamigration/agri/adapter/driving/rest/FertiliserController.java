package com.tools.datamigration.agri.adapter.driving.rest;

import com.tools.datamigration.agri.core.domain.FertiliserPlan;
import com.tools.datamigration.agri.core.usecase.FertiliserAdvisorService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST entry-point for the fertiliser amendment advisor.
 *
 * <p>Endpoint: {@code POST /api/agri/fertiliser-plan}
 *
 * <p>Request body example:
 * <pre>{@code
 * {
 *   "crop": "rice",
 *   "soilProfile": {
 *     "nitrogen": 80, "phosphorus": 40, "potassium": 20,
 *     "temperature": 25, "humidity": 80, "ph": 6.5, "rainfall": 200
 *   }
 * }
 * }</pre>
 */
@Validated
@RestController
@RequestMapping("/api/agri")
@RequiredArgsConstructor
public class FertiliserController {

    private final FertiliserAdvisorService fertiliserAdvisorService;

    /**
     * Produces a fertiliser amendment plan for the submitted soil profile and crop.
     *
     * @param request validated request containing crop name and soil readings
     * @return 200 OK with the structured fertiliser plan
     */
    @PostMapping("/fertiliser-plan")
    public ResponseEntity<FertiliserPlan> fertiliserPlan(@Valid @RequestBody FertiliserRequest request) {
        FertiliserPlan plan = fertiliserAdvisorService.advise(request.soilProfile(), request.crop());
        return ResponseEntity.ok(plan);
    }
}
