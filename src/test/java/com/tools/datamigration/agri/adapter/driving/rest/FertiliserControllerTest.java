package com.tools.datamigration.agri.adapter.driving.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.agri.core.domain.FertiliserPlan;
import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.core.usecase.FertiliserAdvisorService;
import com.tools.datamigration.infrastructure.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Unit-level controller tests for {@link FertiliserController}.
 */
@ExtendWith(MockitoExtension.class)
class FertiliserControllerTest {

    private MockMvc mockMvc;

    @Mock
    private FertiliserAdvisorService fertiliserAdvisorService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final SoilProfile SOIL = new SoilProfile(80, 40, 20, 25, 80, 6.5, 200);

    @BeforeEach
    void setUp() {
        FertiliserController controller = new FertiliserController(fertiliserAdvisorService);
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    void shouldReturn200WithPlan_whenValidRequestIsSent() throws Exception {
        FertiliserPlan plan = new FertiliserPlan("Urea", "DAP", "120 kg/ha", "Pre-sowing", "Split in two doses");
        when(fertiliserAdvisorService.advise(SOIL, "rice")).thenReturn(plan);
        FertiliserRequest request = new FertiliserRequest("rice", SOIL);
        mockMvc.perform(post("/api/agri/fertiliser-plan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.primaryNutrient", is("Urea")))
                .andExpect(jsonPath("$.secondaryNutrient", is("DAP")))
                .andExpect(jsonPath("$.applicationRate", is("120 kg/ha")))
                .andExpect(jsonPath("$.timing", is("Pre-sowing")))
                .andExpect(jsonPath("$.notes", is("Split in two doses")));
    }

    @Test
    void shouldReturn400_whenCropIsBlank() throws Exception {
        FertiliserRequest request = new FertiliserRequest("", SOIL);
        mockMvc.perform(post("/api/agri/fertiliser-plan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
        verify(fertiliserAdvisorService, never()).advise(any(), anyString());
    }

    @Test
    void shouldReturn400_whenSoilProfileIsNull() throws Exception {
        FertiliserRequest request = new FertiliserRequest("rice", null);
        mockMvc.perform(post("/api/agri/fertiliser-plan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
        verify(fertiliserAdvisorService, never()).advise(any(), anyString());
    }

    @Test
    void shouldReturn400_whenRequestBodyIsMissing() throws Exception {
        mockMvc.perform(post("/api/agri/fertiliser-plan")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        verify(fertiliserAdvisorService, never()).advise(any(), anyString());
    }

    @Test
    void shouldDelegateToService_withExactSoilProfileAndCrop() throws Exception {
        FertiliserPlan plan = new FertiliserPlan("Urea", "MOP", "100 kg/ha", "Basal", "");
        when(fertiliserAdvisorService.advise(SOIL, "wheat")).thenReturn(plan);
        FertiliserRequest request = new FertiliserRequest("wheat", SOIL);
        mockMvc.perform(post("/api/agri/fertiliser-plan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
        verify(fertiliserAdvisorService).advise(SOIL, "wheat");
    }
}
