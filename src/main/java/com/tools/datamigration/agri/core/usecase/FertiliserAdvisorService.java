package com.tools.datamigration.agri.core.usecase;

import com.tools.datamigration.agri.core.domain.FertiliserPlan;
import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.core.port.driven.FertiliserAdvisorPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Core use case for fertiliser amendment advisory.
 * Delegates to the outbound {@link FertiliserAdvisorPort}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FertiliserAdvisorService {

    private final FertiliserAdvisorPort fertiliserAdvisorPort;

    /**
     * Produces a fertiliser amendment plan for the given soil profile and crop.
     *
     * @param soilProfile the farmer's current soil readings
     * @param crop        the crop the farmer intends to grow
     * @return a structured fertiliser plan
     */
    public FertiliserPlan advise(SoilProfile soilProfile, String crop) {
        long t0 = System.nanoTime();
        log.info("action=fertiliser-advise status=start crop={}", crop);
        FertiliserPlan plan = fertiliserAdvisorPort.advise(soilProfile, crop);
        log.info("action=fertiliser-advise status=ok crop={} elapsedMs={}",
                crop, (System.nanoTime() - t0) / 1_000_000L);
        return plan;
    }
}
