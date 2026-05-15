package com.tools.datamigration.agri.core.usecase;

import com.tools.datamigration.agri.core.domain.CropRecommendation;
import com.tools.datamigration.agri.core.domain.DiseaseDetectionResult;
import com.tools.datamigration.agri.core.domain.SoilProfile;
import com.tools.datamigration.agri.core.port.driven.CropRecommendationPort;
import com.tools.datamigration.agri.core.port.driven.DiseaseDetectionPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link AgriAdvisoryService}.
 *
 * <p>Verifies that the service correctly delegates to both outbound ports
 * and propagates exceptions without swallowing them.
 */
@ExtendWith(MockitoExtension.class)
class AgriAdvisoryServiceTest {

    @Mock
    private CropRecommendationPort cropRecommendationPort;

    @Mock
    private DiseaseDetectionPort diseaseDetectionPort;

    private AgriAdvisoryService service;

    private static final SoilProfile SOIL = new SoilProfile(90, 42, 43, 20.8, 82.0, 6.5, 202.9);
    private static final byte[] IMAGE_BYTES = new byte[]{(byte) 0xFF, (byte) 0xD8, 0x00};

    @BeforeEach
    void setUp() {
        service = new AgriAdvisoryService(cropRecommendationPort, diseaseDetectionPort);
    }

    @Test
    void shouldReturnCropRecommendation_whenPortResponds() {
        CropRecommendation expected = new CropRecommendation("rice", 0.92, "Irrigate well.");
        when(cropRecommendationPort.recommend(SOIL)).thenReturn(expected);
        CropRecommendation result = service.recommendCrop(SOIL);
        assertThat(result).isEqualTo(expected);
    }

    @Test
    void shouldDelegateToCropRecommendationPort_withExactSoilProfile() {
        when(cropRecommendationPort.recommend(SOIL))
                .thenReturn(new CropRecommendation("wheat", 0.88, "advice"));
        service.recommendCrop(SOIL);
        verify(cropRecommendationPort, times(1)).recommend(SOIL);
        verifyNoMoreInteractions(cropRecommendationPort);
    }

    @Test
    void shouldNotCallDiseaseDetectionPort_whenRecommendingCrop() {
        when(cropRecommendationPort.recommend(SOIL))
                .thenReturn(new CropRecommendation("rice", 0.9, "ok"));
        service.recommendCrop(SOIL);
        verifyNoInteractions(diseaseDetectionPort);
    }

    @Test
    void shouldPropagateException_whenCropRecommendationPortThrows() {
        when(cropRecommendationPort.recommend(SOIL))
                .thenThrow(new IllegalStateException("Gemini parse error"));
        assertThatThrownBy(() -> service.recommendCrop(SOIL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Gemini parse error");
    }

    @Test
    void shouldReturnDiseaseDetectionResult_whenPortResponds() {
        DiseaseDetectionResult expected = new DiseaseDetectionResult("Blast", 0.91, "Apply tricyclazole.");
        when(diseaseDetectionPort.detect(IMAGE_BYTES)).thenReturn(expected);
        DiseaseDetectionResult result = service.detectDisease(IMAGE_BYTES);
        assertThat(result).isEqualTo(expected);
    }

    @Test
    void shouldDelegateToDiseaseDetectionPort_withExactImageBytes() {
        when(diseaseDetectionPort.detect(IMAGE_BYTES))
                .thenReturn(new DiseaseDetectionResult("Healthy", 0.99, ""));
        service.detectDisease(IMAGE_BYTES);
        verify(diseaseDetectionPort, times(1)).detect(IMAGE_BYTES);
        verifyNoMoreInteractions(diseaseDetectionPort);
    }

    @Test
    void shouldNotCallCropRecommendationPort_whenDetectingDisease() {
        when(diseaseDetectionPort.detect(IMAGE_BYTES))
                .thenReturn(new DiseaseDetectionResult("Blight", 0.88, "Copper spray."));
        service.detectDisease(IMAGE_BYTES);
        verifyNoInteractions(cropRecommendationPort);
    }

    @Test
    void shouldPropagateException_whenDiseaseDetectionPortThrows() {
        when(diseaseDetectionPort.detect(IMAGE_BYTES))
                .thenThrow(new IllegalStateException("Gemini parse error"));
        assertThatThrownBy(() -> service.detectDisease(IMAGE_BYTES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Gemini parse error");
    }
}
