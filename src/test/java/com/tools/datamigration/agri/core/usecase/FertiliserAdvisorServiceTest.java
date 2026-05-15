package com.tools.datamigration.agri.core.usecase;

import com.tools.datamigration.agri.core.domain.FertiliserPlan;
import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.core.port.driven.FertiliserAdvisorPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link FertiliserAdvisorService}.
 */
@ExtendWith(MockitoExtension.class)
class FertiliserAdvisorServiceTest {

    @Mock
    private FertiliserAdvisorPort fertiliserAdvisorPort;

    private FertiliserAdvisorService service;

    private static final SoilProfile SOIL = new SoilProfile(80, 40, 20, 25, 80, 6.5, 200);

    @BeforeEach
    void setUp() {
        service = new FertiliserAdvisorService(fertiliserAdvisorPort);
    }

    @Test
    void shouldDelegateToPort_andReturnPlan() {
        FertiliserPlan expected = new FertiliserPlan("Urea", "DAP", "120 kg/ha", "Pre-sowing", "Split in two doses");
        when(fertiliserAdvisorPort.advise(SOIL, "rice")).thenReturn(expected);
        FertiliserPlan result = service.advise(SOIL, "rice");
        assertThat(result).isEqualTo(expected);
        verify(fertiliserAdvisorPort).advise(SOIL, "rice");
    }

    @Test
    void shouldPassCropToPort() {
        FertiliserPlan plan = new FertiliserPlan("", "", "", "", "");
        when(fertiliserAdvisorPort.advise(SOIL, "mustard")).thenReturn(plan);
        service.advise(SOIL, "mustard");
        verify(fertiliserAdvisorPort).advise(SOIL, "mustard");
    }
}
