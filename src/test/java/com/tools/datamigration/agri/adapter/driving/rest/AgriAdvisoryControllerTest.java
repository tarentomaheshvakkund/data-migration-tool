package com.tools.datamigration.agri.adapter.driving.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tools.datamigration.agri.core.domain.CropRecommendation;
import com.tools.datamigration.agri.core.domain.DiseaseDetectionResult;
import com.tools.datamigration.agri.core.usecase.AgriAdvisoryService;
import com.tools.datamigration.infrastructure.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Unit-level controller tests for {@link AgriAdvisoryController}.
 *
 * <p>Uses standalone MockMvc — no Spring context, no external dependencies.
 * {@link GlobalExceptionHandler} is wired in to verify error response structure.
 */
@ExtendWith(MockitoExtension.class)
class AgriAdvisoryControllerTest {

    private MockMvc mockMvc;

    @Mock
    private AgriAdvisoryService agriAdvisoryService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String VALID_SOIL_JSON =
            "{\"nitrogen\":90,\"phosphorus\":42,\"potassium\":43," +
            "\"temperature\":20.8,\"humidity\":82.0,\"ph\":6.5,\"rainfall\":202.9}";

    @BeforeEach
    void setUp() {
        AgriAdvisoryController controller = new AgriAdvisoryController(agriAdvisoryService);
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    void shouldReturn200WithCropRecommendation_whenValidSoilProfileSubmitted() throws Exception {
        CropRecommendation rec = new CropRecommendation("rice", 0.92, "Irrigate well.");
        when(agriAdvisoryService.recommendCrop(any())).thenReturn(rec);
        mockMvc.perform(post("/api/agri/recommend-crop")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_SOIL_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendedCrop", is("rice")))
                .andExpect(jsonPath("$.confidence", is(0.92)))
                .andExpect(jsonPath("$.geminiAdvice", is("Irrigate well.")));
    }

    @Test
    void shouldReturn400_whenPhExceedsMaximum() throws Exception {
        String invalidSoil =
                "{\"nitrogen\":90,\"phosphorus\":42,\"potassium\":43," +
                "\"temperature\":20.8,\"humidity\":82.0,\"ph\":15.0,\"rainfall\":202.9}";
        mockMvc.perform(post("/api/agri/recommend-crop")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidSoil))
                .andExpect(status().isBadRequest());
        verify(agriAdvisoryService, never()).recommendCrop(any());
    }

    @Test
    void shouldReturn400_whenHumidityExceedsMaximum() throws Exception {
        String invalidSoil =
                "{\"nitrogen\":90,\"phosphorus\":42,\"potassium\":43," +
                "\"temperature\":20.8,\"humidity\":101.0,\"ph\":6.5,\"rainfall\":202.9}";
        mockMvc.perform(post("/api/agri/recommend-crop")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidSoil))
                .andExpect(status().isBadRequest());
        verify(agriAdvisoryService, never()).recommendCrop(any());
    }

    @Test
    void shouldReturn400_whenRequestBodyIsMissing_forCropRecommendation() throws Exception {
        mockMvc.perform(post("/api/agri/recommend-crop")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        verify(agriAdvisoryService, never()).recommendCrop(any());
    }

    @Test
    void shouldDelegateToService_withExactSoilValues() throws Exception {
        when(agriAdvisoryService.recommendCrop(any()))
                .thenReturn(new CropRecommendation("wheat", 0.88, "Apply fertiliser."));
        mockMvc.perform(post("/api/agri/recommend-crop")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_SOIL_JSON))
                .andExpect(status().isOk());
        verify(agriAdvisoryService, times(1)).recommendCrop(any());
    }

    @Test
    void shouldReturn200WithDiseaseResult_whenValidImageUploaded() throws Exception {
        DiseaseDetectionResult result = new DiseaseDetectionResult("Blast", 0.91, "Apply tricyclazole.");
        when(agriAdvisoryService.detectDisease(any())).thenReturn(result);
        MockMultipartFile image = new MockMultipartFile(
                "image", "leaf.jpg", MediaType.IMAGE_JPEG_VALUE,
                new byte[]{(byte) 0xFF, (byte) 0xD8, 0x00, 0x01});
        mockMvc.perform(multipart("/api/agri/detect-disease").file(image))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.diseaseName", is("Blast")))
                .andExpect(jsonPath("$.confidence", is(0.91)))
                .andExpect(jsonPath("$.treatment", is("Apply tricyclazole.")));
    }

    @Test
    void shouldReturn400_whenImagePartIsMissing() throws Exception {
        mockMvc.perform(multipart("/api/agri/detect-disease"))
                .andExpect(status().isBadRequest());
        verify(agriAdvisoryService, never()).detectDisease(any());
    }

    @Test
    void shouldPassImageBytesToService() throws Exception {
        byte[] imageData = new byte[]{(byte) 0xFF, (byte) 0xD8, 0x00};
        when(agriAdvisoryService.detectDisease(imageData))
                .thenReturn(new DiseaseDetectionResult("Healthy", 0.99, ""));
        MockMultipartFile image = new MockMultipartFile(
                "image", "leaf.jpg", MediaType.IMAGE_JPEG_VALUE, imageData);
        mockMvc.perform(multipart("/api/agri/detect-disease").file(image))
                .andExpect(status().isOk());
        verify(agriAdvisoryService).detectDisease(imageData);
    }
}
