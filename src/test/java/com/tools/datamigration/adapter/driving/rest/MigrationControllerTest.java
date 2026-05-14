package com.tools.datamigration.adapter.driving.rest;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.domain.MigrationResult;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.port.driven.JobRepository;
import com.tools.datamigration.core.port.driving.ExecuteMigrationUseCase;
import com.tools.datamigration.core.port.driving.SubmitMigrationUseCase;
import com.tools.datamigration.core.port.driven.TemplateParserPort;
import com.tools.datamigration.core.port.driven.FailedRowRepository;
import com.tools.datamigration.infrastructure.config.ServerProperties;
import com.tools.datamigration.infrastructure.exception.GlobalExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class MigrationControllerTest {

    private MockMvc mockMvc;

    @Mock
    private TemplateParserPort templateParser;

    @Mock
    private ExecuteMigrationUseCase useCase;

    @Mock
    private SubmitMigrationUseCase submitUseCase;

    @Mock
    private JobRepository jobRepository;

    @Mock
    private FailedRowRepository failedRowRepository;

    @Mock
    private ServerProperties serverProperties;

    @Mock
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        when(serverProperties.getKafkaBootstrapServers()).thenReturn("localhost:9092");
        MigrationController controller = new MigrationController(
                templateParser, useCase, submitUseCase, jobRepository,
                failedRowRepository, serverProperties, objectMapper);
        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldReturnSuccessWhenMigrationCompletes() throws Exception {
        MigrationTemplate template = twoColumnInsertTemplate();
        MigrationResult result = MigrationResult.of("cb_users", "UPSERT", 1000, 900, 100, 0, 1500);
        when(templateParser.parse(any())).thenReturn(template);
        when(useCase.execute(any(), any())).thenReturn(result);

        MockMultipartFile templateFile = new MockMultipartFile(
                "template", "cb_users.yaml", "text/plain", "tableName: cb_users".getBytes());
        MockMultipartFile dataFile = new MockMultipartFile(
                "data", "users.csv", "text/csv", "id,name\nabc,Alice".getBytes());

        mockMvc.perform(multipart("/api/migration/execute")
                        .file(templateFile)
                        .file(dataFile))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.tableName", is("cb_users")))
                .andExpect(jsonPath("$.data.totalRowsRead", is(1000)))
                .andExpect(jsonPath("$.data.rowsInserted", is(900)));
    }

    @Test
    void shouldReturnBadRequestWhenTemplateIsInvalid() throws Exception {
        when(templateParser.parse(any()))
                .thenThrow(new IllegalArgumentException("'tableName' is required"));

        MockMultipartFile templateFile = new MockMultipartFile(
                "template", "bad.yaml", "text/plain", "{}".getBytes());
        MockMultipartFile dataFile = new MockMultipartFile(
                "data", "data.csv", "text/csv", "id\n1".getBytes());

        mockMvc.perform(multipart("/api/migration/execute")
                        .file(templateFile)
                        .file(dataFile))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success", is(false)))
                .andExpect(jsonPath("$.message", is("'tableName' is required")));
    }

    @Test
    void shouldReturnBadRequestWhenMigrationValidationFails() throws Exception {
        MigrationTemplate template = twoColumnInsertTemplate();
        when(templateParser.parse(any())).thenReturn(template);
        when(useCase.execute(any(), any()))
                .thenThrow(new IllegalArgumentException("at least one column is required"));

        MockMultipartFile templateFile = new MockMultipartFile(
                "template", "t.yaml", "text/plain", "tableName: users".getBytes());
        MockMultipartFile dataFile = new MockMultipartFile(
                "data", "d.csv", "text/csv", "id,name\n1,Bob".getBytes());

        mockMvc.perform(multipart("/api/migration/execute")
                        .file(templateFile)
                        .file(dataFile))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success", is(false)));
    }

    @Test
    void shouldReturnInternalServerErrorOnMigrationException() throws Exception {
        MigrationTemplate template = twoColumnInsertTemplate();
        when(templateParser.parse(any())).thenReturn(template);
        when(useCase.execute(any(), any()))
                .thenThrow(new MigrationException("COPY protocol error"));

        MockMultipartFile templateFile = new MockMultipartFile(
                "template", "t.yaml", "text/plain", "tableName: users".getBytes());
        MockMultipartFile dataFile = new MockMultipartFile(
                "data", "d.csv", "text/csv", "id,name\n1,Bob".getBytes());

        mockMvc.perform(multipart("/api/migration/execute")
                        .file(templateFile)
                        .file(dataFile))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.success", is(false)));
    }

    @Test
    void shouldReturnBadRequestWhenTemplateFileIsMissing() throws Exception {
        MockMultipartFile dataFile = new MockMultipartFile(
                "data", "d.csv", "text/csv", "id\n1".getBytes());

        mockMvc.perform(multipart("/api/migration/execute")
                        .file(dataFile))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnBadRequestWhenDataFileIsMissingForCsvSource() throws Exception {
        MigrationTemplate template = twoColumnInsertTemplate();
        when(templateParser.parse(any())).thenReturn(template);

        MockMultipartFile templateFile = new MockMultipartFile(
                "template", "t.yaml", "text/plain", "tableName: users".getBytes());

        mockMvc.perform(multipart("/api/migration/execute")
                        .file(templateFile))
                .andExpect(status().isBadRequest());
    }

    private MigrationTemplate twoColumnInsertTemplate() {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("cb_users");
        t.setOperation(Operation.INSERT);
        t.setBatchSize(500);
        ColumnDefinition id = new ColumnDefinition();
        id.setTargetField("id");
        id.setType(ColumnType.STRING);
        id.setPrimaryKey(true);
        ColumnDefinition name = new ColumnDefinition();
        name.setTargetField("name");
        name.setType(ColumnType.STRING);
        t.setColumns(List.of(id, name));
        return t;
    }
}
