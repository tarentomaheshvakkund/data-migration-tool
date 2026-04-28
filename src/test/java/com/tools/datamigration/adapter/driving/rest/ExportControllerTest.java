package com.tools.datamigration.adapter.driving.rest;

import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.port.driving.ExportTableUseCase;
import com.tools.datamigration.infrastructure.config.ServerProperties;
import com.tools.datamigration.infrastructure.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ExportControllerTest {

    private static final String VALID_YAML = """
            sourceType: POSTGRESQL
            tableName: records
            batchSize: 100
            """;

    @Mock private ExportTableUseCase exportUseCase;
    @Mock private ServerProperties serverProperties;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp(@TempDir Path tempDir) throws Exception {
        when(serverProperties.getExportOutputDir()).thenReturn(tempDir.toString());
        ExportController controller = new ExportController(exportUseCase, serverProperties);
        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private MockMultipartFile yamlPart(String body) {
        return new MockMultipartFile("template", "export.yaml", "text/yaml",
                body.getBytes());
    }

    @Test
    void downloadShouldStreamCsvAttachment() throws Exception {
        doAnswer(inv -> {
            OutputStream out = inv.getArgument(1);
            out.write("id,name\n1,Alice\n".getBytes());
            return null;
        }).when(exportUseCase).export(any(ExportRequest.class), any(OutputStream.class));

        MvcResult started = mockMvc.perform(multipart("/api/export/download").file(yamlPart(VALID_YAML)))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        containsString("records_" + LocalDate.now() + ".csv")))
                .andExpect(content().contentType(MediaType.parseMediaType("text/csv")))
                .andExpect(content().string("id,name\n1,Alice\n"));
    }

    @Test
    void saveShouldWriteFileAndReturnJson() throws Exception {
        doAnswer(inv -> {
            OutputStream out = inv.getArgument(1);
            out.write("id\n1\n".getBytes());
            return null;
        }).when(exportUseCase).export(any(ExportRequest.class), any(OutputStream.class));

        mockMvc.perform(multipart("/api/export/save").file(yamlPart(VALID_YAML)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.filePath", containsString(".csv")))
                .andExpect(jsonPath("$.data.fileSizeBytes", is(5)));
    }

    @Test
    void shouldRejectEmptyTemplate() throws Exception {
        MockMultipartFile empty = new MockMultipartFile(
                "template", "export.yaml", "text/yaml", new byte[0]);

        mockMvc.perform(multipart("/api/export/save").file(empty))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success", is(false)))
                .andExpect(jsonPath("$.message", containsString("template")));
    }

    @Test
    void shouldRejectMalformedYaml() throws Exception {
        MockMultipartFile bad = yamlPart("sourceType: [unclosed");

        mockMvc.perform(multipart("/api/export/save").file(bad))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success", is(false)));
    }

    @Test
    void shouldPropagateMigrationExceptionOnSave() throws Exception {
        doAnswer(inv -> { throw new MigrationException("db gone"); })
                .when(exportUseCase).export(any(ExportRequest.class), any(OutputStream.class));

        mockMvc.perform(multipart("/api/export/save").file(yamlPart(VALID_YAML)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.success", is(false)));
    }

    @Test
    void shouldCreateOutputDirectoryOnStartup(@TempDir Path tempDir) throws Exception {
        Path nested = tempDir.resolve("nested").resolve("sub");
        when(serverProperties.getExportOutputDir()).thenReturn(nested.toString());

        new ExportController(exportUseCase, serverProperties);

        assertThat(Files.isDirectory(nested)).isTrue();
    }
}
