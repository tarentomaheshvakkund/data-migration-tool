package com.tools.datamigration.adapter.driving.rest;

import com.tools.datamigration.core.domain.ColumnDefinition;
import com.tools.datamigration.core.domain.ColumnType;
import com.tools.datamigration.core.domain.FailedRow;
import com.tools.datamigration.core.domain.JobStatus;
import com.tools.datamigration.core.domain.MigrationJob;
import com.tools.datamigration.core.domain.MigrationTemplate;
import com.tools.datamigration.core.domain.Operation;
import com.tools.datamigration.core.domain.SourceType;
import com.tools.datamigration.core.domain.TargetType;
import com.tools.datamigration.core.port.driven.FailedRowRepository;
import com.tools.datamigration.core.port.driven.JobRepository;
import com.tools.datamigration.core.port.driven.TemplateParserPort;
import com.tools.datamigration.core.port.driving.ExecuteMigrationUseCase;
import com.tools.datamigration.core.port.driving.SubmitMigrationUseCase;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class MigrationControllerAsyncTest {

    private MockMvc mockMvc;

    @Mock private TemplateParserPort templateParser;
    @Mock private ExecuteMigrationUseCase useCase;
    @Mock private SubmitMigrationUseCase submitUseCase;
    @Mock private JobRepository jobRepository;
    @Mock private FailedRowRepository failedRowRepository;
    @Mock private ServerProperties serverProperties;
    @Mock private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        when(serverProperties.getKafkaBootstrapServers()).thenReturn("localhost:9092");
        MigrationController controller = new MigrationController(
                templateParser, useCase, submitUseCase, jobRepository,
                failedRowRepository, serverProperties, objectMapper);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void submitReturns202WithJobIdAndPendingStatus() throws Exception {
        MigrationTemplate template = csvTemplate();
        MigrationJob job = MigrationJob.newPending("t.yaml", SourceType.CSV, TargetType.DATABASE);
        when(templateParser.parse(any())).thenReturn(template);
        when(submitUseCase.submit(any(), any(), any())).thenReturn(job);

        MockMultipartFile templateFile = new MockMultipartFile(
                "template", "t.yaml", "text/plain", "tableName: users".getBytes());
        MockMultipartFile dataFile = new MockMultipartFile(
                "data", "d.csv", "text/csv", "id\n1".getBytes());

        mockMvc.perform(multipart("/api/migration/submit").file(templateFile).file(dataFile))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.jobId", is(job.getJobId())))
                .andExpect(jsonPath("$.data.status", is("PENDING")));
    }

    @Test
    void statusReturnsJobWhenFound() throws Exception {
        MigrationJob job = MigrationJob.newPending("t.yaml", SourceType.CSV, TargetType.DATABASE);
        job.setStatus(JobStatus.RUNNING);
        job.setStartedAt(Instant.now());
        when(jobRepository.findById(job.getJobId())).thenReturn(Optional.of(job));

        mockMvc.perform(get("/api/migration/status/{id}", job.getJobId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.jobId", is(job.getJobId())))
                .andExpect(jsonPath("$.data.status", is("RUNNING")));
    }

    @Test
    void statusReturns404WhenUnknown() throws Exception {
        when(jobRepository.findById("missing")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/migration/status/{id}", "missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success", is(false)));
    }

    @Test
    void jobsReturnsList() throws Exception {
        MigrationJob a = MigrationJob.newPending("a.yaml", SourceType.CSV, TargetType.DATABASE);
        MigrationJob b = MigrationJob.newPending("b.yaml", SourceType.CSV, TargetType.KAFKA);
        when(jobRepository.findAll()).thenReturn(List.of(a, b));

        mockMvc.perform(get("/api/migration/jobs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", notNullValue()))
                .andExpect(jsonPath("$.data.length()", is(2)));
    }

    @Test
    void errorsReturns404WhenJobNotFound() throws Exception {
        when(jobRepository.findById("unknown-job")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/migration/errors/{id}", "unknown-job"))
                .andExpect(status().isNotFound());
    }

    @Test
    void errorsReturnsHeaderOnlyWhenNoFailures() throws Exception {
        MigrationJob job = MigrationJob.newPending("t.yaml", SourceType.CSV, TargetType.DATABASE);
        when(jobRepository.findById(job.getJobId())).thenReturn(Optional.of(job));
        when(failedRowRepository.findAll(job.getJobId())).thenReturn(List.of());

        MvcResult started = mockMvc.perform(get("/api/migration/errors/{id}", job.getJobId()))
                .andExpect(request().asyncStarted())
                .andReturn();
        mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        containsString("failed-rows-" + job.getJobId())))
                .andExpect(content().string(containsString("rowIndex,errorMessage")));
    }

    @Test
    void errorsReturnsCsvRowsForFailedEntries() throws Exception {
        MigrationJob job = MigrationJob.newPending("t.yaml", SourceType.CSV, TargetType.DATABASE);
        FailedRow row = new FailedRow(5L, Map.of("id", "bad-val"), "Cannot parse UUID");
        when(jobRepository.findById(job.getJobId())).thenReturn(Optional.of(job));
        when(failedRowRepository.findAll(job.getJobId())).thenReturn(List.of(row));

        MvcResult started = mockMvc.perform(get("/api/migration/errors/{id}", job.getJobId()))
                .andExpect(request().asyncStarted())
                .andReturn();
        mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("5")))
                .andExpect(content().string(containsString("Cannot parse UUID")))
                .andExpect(content().string(containsString("bad-val")));
    }

    @Test
    void errorsEscapesCommasInCsvValues() throws Exception {
        MigrationJob job = MigrationJob.newPending("t.yaml", SourceType.CSV, TargetType.DATABASE);
        FailedRow row = new FailedRow(1L, Map.of("name", "Smith, John"), "constraint violation");
        when(jobRepository.findById(job.getJobId())).thenReturn(Optional.of(job));
        when(failedRowRepository.findAll(job.getJobId())).thenReturn(List.of(row));

        MvcResult started = mockMvc.perform(get("/api/migration/errors/{id}", job.getJobId()))
                .andExpect(request().asyncStarted())
                .andReturn();
        mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"Smith, John\"")));
    }

    private static MigrationTemplate csvTemplate() {
        MigrationTemplate t = new MigrationTemplate();
        t.setTableName("users");
        t.setOperation(Operation.INSERT);
        t.setBatchSize(500);
        ColumnDefinition id = new ColumnDefinition();
        id.setTargetField("id");
        id.setType(ColumnType.STRING);
        id.setPrimaryKey(true);
        t.setColumns(List.of(id));
        return t;
    }
}

